package com.hnz.luck5.module.lottery.service;

import cn.hutool.crypto.digest.DigestUtil;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_DUPLICATE_TOO_SOON;

/** Atomically rejects the same member command during the ten-second room interval across application instances. */
@Component
public class LotteryDuplicateBetGuard {

    private static final Duration DUPLICATE_INTERVAL = Duration.ofSeconds(10);
    private static final String KEY_PREFIX = "lucky5:room:duplicate-bet:";

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public void check(MemberDO member, String content) {
        String normalized = content == null ? "" : content.strip().replaceAll("[\\s\\u3000]+", "");
        String key = KEY_PREFIX + TenantContextHolder.getRequiredTenantId() + ":" + member.getUserId()
                + ":" + member.getId() + ":" + DigestUtil.sha256Hex(normalized);
        Boolean accepted = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", DUPLICATE_INTERVAL);
        if (!Boolean.TRUE.equals(accepted)) {
            throw exception(BET_DUPLICATE_TOO_SOON);
        }
    }
}
