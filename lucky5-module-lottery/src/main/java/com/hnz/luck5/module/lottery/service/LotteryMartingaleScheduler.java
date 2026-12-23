package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.lottery.dal.dataobject.MartingaleExecutionDO;
import com.hnz.luck5.module.lottery.dal.mysql.MartingaleExecutionMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@RequiredArgsConstructor
public class LotteryMartingaleScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(LotteryMartingaleScheduler.class);
    private final MartingaleExecutionMapper executionMapper;
    private final LotteryMartingaleWorker worker;
    private final LotteryMartingaleService martingaleService;
    private final AtomicBoolean polling = new AtomicBoolean(false);

    @Scheduled(initialDelayString = "${lottery.martingale.initial-delay-ms:5000}",
            fixedDelayString = "${lottery.martingale.poll-interval-ms:1000}")
    public void processDue() {
        if (!polling.compareAndSet(false, true)) return;
        try {
            List<MartingaleExecutionDO> tasks = TenantUtils.executeIgnore(() -> DataPermissionUtils.executeIgnore(
                    () -> executionMapper.selectList(new LambdaQueryWrapper<MartingaleExecutionDO>()
                            .eq(MartingaleExecutionDO::getStatus, "SCHEDULED")
                            .le(MartingaleExecutionDO::getNextAttemptAt, LocalDateTime.now())
                            .orderByAsc(MartingaleExecutionDO::getNextAttemptAt)
                            .orderByAsc(MartingaleExecutionDO::getCreateTime).last("LIMIT 20"))));
            for (MartingaleExecutionDO task : tasks) {
                try {
                    TenantUtils.execute(task.getTenantId(), () -> worker.execute(task.getId(), task.getUserId()));
                } catch (RuntimeException ex) {
                    LOGGER.warn("倍投执行失败 tenant={} user={} plan={} period={}", task.getTenantId(),
                            task.getUserId(), task.getPlanId(), task.getPeriod());
                    try {
                        TenantUtils.execute(task.getTenantId(), () -> worker.fail(task.getId(), task.getUserId(), ex));
                    } catch (RuntimeException failure) {
                        LOGGER.error("倍投失败状态保存异常 execution={}", task.getId(), failure);
                    }
                }
            }
        } finally {
            polling.set(false);
        }
    }

    @Scheduled(initialDelayString = "${lottery.martingale.reconcile-initial-delay-ms:15000}",
            fixedDelayString = "${lottery.martingale.reconcile-interval-ms:30000}")
    public void reconcileOpenIssues() {
        List<Map<String, Object>> scopes = TenantUtils.executeIgnore(() -> DataPermissionUtils.executeIgnore(
                executionMapper::selectMissingOpenScopes));
        for (Map<String, Object> scope : scopes) {
            Long tenantId = ((Number) scope.get("tenantId")).longValue();
            Long userId = ((Number) scope.get("userId")).longValue();
            String period = (String) scope.get("period");
            try {
                TenantUtils.execute(tenantId, () -> martingaleService.schedule(userId, period));
            } catch (RuntimeException ex) {
                LOGGER.error("倍投开盘补偿失败 tenant={} user={} period={}", tenantId, userId, period, ex);
            }
        }
    }
}
