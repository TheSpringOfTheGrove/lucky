package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hnz.luck5.framework.common.exception.ErrorCode;
import com.hnz.luck5.framework.common.util.json.JsonUtils;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.lottery.dal.dataobject.LinkConfigDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.mysql.LinkConfigMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotteryDrawPushService {

    private static final ZoneId DRAW_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Duration DRAW_NOTICE_LIFETIME = Duration.ofSeconds(90);
    private static final ErrorCode INVALID_SUBSCRIPTION = new ErrorCode(400, "开奖推送订阅无效");
    private static final ErrorCode NOT_CONFIGURED = new ErrorCode(503, "开奖推送暂未配置");
    private static final DefaultRedisScript<Long> REMOVE_SUBSCRIPTION = new DefaultRedisScript<>(
            """
            if redis.call('HGET', KEYS[1], ARGV[1]) == ARGV[2] then
                return redis.call('HDEL', KEYS[1], ARGV[1])
            end
            return 0
            """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE_CLAIM = new DefaultRedisScript<>(
            """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final LotteryWebPushClient client;
    private final StringRedisTemplate redis;
    private final MemberMapper memberMapper;
    private final LinkConfigMapper linkConfigMapper;
    private final Set<String> active = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 4, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> {
                Thread thread = new Thread(task, "lottery-draw-push");
                thread.setDaemon(true);
                return thread;
            });

    public String publicKey() {
        return client.publicKey();
    }

    public boolean isSubscribed(MemberDO member, String endpoint) {
        Subscription subscription = readSubscription(member, endpoint);
        return sameMember(subscription, member);
    }

    public void subscribe(MemberDO member, String mode, String endpoint, String key, String auth) {
        if (client.publicKey().isEmpty()) throw exception(NOT_CONFIGURED);
        if (!LotteryWebPushClient.isPushEndpoint(endpoint) || !LotteryWebPushClient.hasSubscriptionKeys(key, auth)) {
            throw exception(INVALID_SUBSCRIPTION);
        }
        Subscription subscription = new Subscription(member.getId(), member.getOpenId(), mode,
                endpoint, key, auth, Instant.now().toEpochMilli());
        redis.<String, String>opsForHash().put(ownerKey(member), endpoint, JsonUtils.toJsonString(subscription));
    }

    public void unsubscribe(MemberDO member, String endpoint) {
        String key = ownerKey(member);
        String stored = redis.<String, String>opsForHash().get(key, endpoint);
        if (stored != null && sameMember(JsonUtils.parseObject(stored, Subscription.class), member)) {
            redis.execute(REMOVE_SUBSCRIPTION, List.of(key), endpoint, stored);
        }
    }

    private Subscription readSubscription(MemberDO member, String endpoint) {
        String stored = redis.<String, String>opsForHash().get(ownerKey(member), endpoint);
        return stored == null ? null : JsonUtils.parseObject(stored, Subscription.class);
    }

    private static boolean sameMember(Subscription subscription, MemberDO member) {
        return subscription != null && Objects.equals(subscription.memberId(), member.getId())
                && Objects.equals(subscription.openId(), member.getOpenId());
    }

    private static String ownerKey(MemberDO member) {
        return ownerKey(TenantContextHolder.getRequiredTenantId(), member.getUserId());
    }

    private static String ownerKey(Long tenantId, Long userId) {
        return "lottery:draw-push:" + tenantId + ":" + userId;
    }

    @TransactionalEventListener
    public void onVerifiedDraw(VerifiedDraw event) {
        if (client.publicKey().isEmpty() || remainingSeconds(event) == 0) return;
        String job = ownerKey(event.tenantId(), event.userId()) + ":" + event.period();
        if (!active.add(job)) return;
        try {
            workers.execute(() -> {
                try {
                    TenantUtils.execute(event.tenantId(), () -> deliver(event));
                } catch (RuntimeException ex) {
                    log.warn("开奖推送处理失败 tenant={} user={} period={} type={}", event.tenantId(),
                            event.userId(), event.period(), ex.getClass().getSimpleName());
                } finally {
                    active.remove(job);
                }
            });
        } catch (RejectedExecutionException ex) {
            active.remove(job);
            log.warn("开奖推送队列已满 tenant={} user={} period={}", event.tenantId(), event.userId(), event.period());
        }
    }

    private void deliver(VerifiedDraw event) {
        String subscriptionsKey = ownerKey(event.tenantId(), event.userId());
        Map<String, String> subscriptions = redis.<String, String>opsForHash().entries(subscriptionsKey);
        if (subscriptions.isEmpty() || remainingSeconds(event) == 0) return;
        LinkConfigDO links = DataPermissionUtils.executeIgnore(() -> linkConfigMapper.selectOne(
                new LambdaQueryWrapper<LinkConfigDO>().eq(LinkConfigDO::getUserId, event.userId()).last("LIMIT 1")));
        for (Map.Entry<String, String> entry : subscriptions.entrySet()) {
            int ttl = remainingSeconds(event);
            if (ttl == 0 || Thread.currentThread().isInterrupted()) break;
            Subscription subscription = JsonUtils.parseObject(entry.getValue(), Subscription.class);
            if (subscription == null || subscription.enabledAt() > drawInstant(event).toEpochMilli()) continue;
            boolean roomEnabled = "PRIVATE".equals(subscription.mode())
                    ? links != null && Boolean.TRUE.equals(links.getPrivateLinkEnabled())
                    : links == null || !Boolean.FALSE.equals(links.getGroupLinkEnabled());
            if (!roomEnabled) continue;
            String claimKey = subscriptionsKey + ":sent:" + event.period() + ":" + entry.getKey();
            String claim = UUID.randomUUID().toString();
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(claimKey, claim, Duration.ofMinutes(5)))) continue;
            MemberDO member = memberMapper.selectOne(new LambdaQueryWrapper<MemberDO>()
                    .eq(MemberDO::getId, subscription.memberId()).eq(MemberDO::getUserId, event.userId()));
            if (member == null || !sameMember(subscription, member)) {
                redis.execute(REMOVE_SUBSCRIPTION, List.of(subscriptionsKey), entry.getKey(), entry.getValue());
                continue;
            }
            // The subscription may have been disabled while this draw was queued.
            if (!Objects.equals(entry.getValue(), redis.<String, String>opsForHash().get(subscriptionsKey, entry.getKey()))) {
                redis.execute(RELEASE_CLAIM, List.of(claimKey), claim);
                continue;
            }
            send(event, subscriptionsKey, entry, subscription, claimKey, claim, ttl);
        }
    }

    private void send(VerifiedDraw event, String subscriptionsKey, Map.Entry<String, String> entry,
                      Subscription subscription, String claimKey, String claim, int ttl) {
        String path = ("PRIVATE".equals(subscription.mode()) ? "/p/" : "/g/")
                + UriUtils.encodePathSegment(subscription.openId(), StandardCharsets.UTF_8)
                + "?tenantId=" + event.tenantId();
        byte[] payload = JsonUtils.toJsonString(Map.of(
                "title", "开奖提醒", "period", event.period(), "result", event.result(), "url", path
        )).getBytes(StandardCharsets.UTF_8);
        try {
            int status = client.send(subscription.endpoint(), subscription.key(), subscription.auth(), payload, ttl);
            if (status == 404 || status == 410) {
                redis.execute(REMOVE_SUBSCRIPTION, List.of(subscriptionsKey), entry.getKey(), entry.getValue());
            } else if (status >= 300) {
                log.warn("开奖推送未受理 tenant={} user={} period={} HTTP={}", event.tenantId(), event.userId(),
                        event.period(), status);
                if (status >= 500 || status == 429) redis.execute(RELEASE_CLAIM, List.of(claimKey), claim);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("发送开奖推送失败 tenant={} user={} period={} type={}", event.tenantId(), event.userId(),
                    event.period(), ex.getClass().getSimpleName());
        }
    }

    private static Instant drawInstant(VerifiedDraw event) {
        return event.drawTime().atZone(DRAW_ZONE).toInstant();
    }

    static int remainingSeconds(VerifiedDraw event) {
        if (event.drawTime() == null) return 0;
        long age = Duration.between(drawInstant(event), Instant.now()).toSeconds();
        return age < -5 ? 0 : (int) Math.max(0, DRAW_NOTICE_LIFETIME.toSeconds() - Math.max(0, age));
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }

    record Subscription(String memberId, String openId, String mode, String endpoint, String key, String auth,
                        long enabledAt) {
    }

    public record VerifiedDraw(Long tenantId, Long userId, String period, String result, LocalDateTime drawTime) {
    }
}
