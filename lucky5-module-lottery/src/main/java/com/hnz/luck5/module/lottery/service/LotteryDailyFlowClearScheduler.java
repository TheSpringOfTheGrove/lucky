package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.lottery.dal.dataobject.SwitchSettingDO;
import com.hnz.luck5.module.lottery.dal.mysql.SwitchSettingMapper;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

@Component
@RequiredArgsConstructor
public class LotteryDailyFlowClearScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(LotteryDailyFlowClearScheduler.class);
    private static final String DAILY_CLEAR = "dailyClear";
    private static final String LOCK_KEY = "lucky5:daily-flow-clear";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalTime CLEAR_TIME = LocalTime.of(6, 50);

    private final SwitchSettingMapper switchSettingMapper;
    private final LotteryDailyFlowClearService clearService;
    private final RedissonClient redissonClient;

    @Scheduled(cron = "${lottery.daily-clear.cron:0 50 6 * * *}",
            zone = "${lottery.daily-clear.zone:Asia/Shanghai}")
    public void clearEnabledOwners() {
        RLock lock = redissonClient.getLock(LOCK_KEY);
        if (!lock.tryLock()) return;
        try {
            LocalDateTime cutoff = LocalDate.now(BUSINESS_ZONE).atTime(CLEAR_TIME);
            List<OwnerScope> scopes = TenantUtils.executeIgnore(() -> DataPermissionUtils.executeIgnore(
                    () -> switchSettingMapper.selectList(new LambdaQueryWrapper<SwitchSettingDO>()
                                    .eq(SwitchSettingDO::getSettingKey, DAILY_CLEAR)
                                    .eq(SwitchSettingDO::getEnabled, true)
                                    .orderByAsc(SwitchSettingDO::getTenantId)
                                    .orderByAsc(SwitchSettingDO::getUserId)))
                            .stream().map(setting -> new OwnerScope(setting.getTenantId(), setting.getUserId()))
                            .distinct().toList());
            for (OwnerScope scope : scopes) {
                try {
                    TenantUtils.execute(scope.tenantId(),
                            () -> clearService.clearDailyIfEnabled(scope.userId(), cutoff));
                } catch (RuntimeException ex) {
                    // One owner must never block another owner or the room/opening workflows.
                    LOGGER.error("每日流水清理失败 tenant={} user={} cutoff={}",
                            scope.tenantId(), scope.userId(), cutoff, ex);
                }
            }
        } finally {
            if (lock.isHeldByCurrentThread()) lock.unlock();
        }
    }

    private record OwnerScope(Long tenantId, Long userId) {
    }
}
