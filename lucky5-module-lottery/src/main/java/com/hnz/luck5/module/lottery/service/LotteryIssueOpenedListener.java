package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.lottery.dal.mysql.LotteryConfigMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
public class LotteryIssueOpenedListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(LotteryIssueOpenedListener.class);

    private final LotteryAutoProxyService autoProxyService;
    private final LotteryPlayerFollowService playerFollowService;
    private final LotteryConfigMapper lotteryConfigMapper;
    private final TransactionTemplate transactionTemplate;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handle(LotteryIssueOpenedEvent event) {
        try {
            withActiveOwner(event.tenantId(), event.userId(), () -> playerFollowService.schedule(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("玩家跟单排期失败 tenant={} user={} period={}", event.tenantId(), event.userId(), event.period(), ex);
        }
        try {
            withActiveOwner(event.tenantId(), event.userId(), () -> autoProxyService.run(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("自动托执行失败 tenant={} user={} period={}", event.tenantId(), event.userId(), event.period(), ex);
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleRoomStarted(LotteryRoomStartedEvent event) {
        try {
            withActiveOwner(event.tenantId(), event.userId(), () -> autoProxyService.runNow(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("房间启动后自动托排期失败 tenant={} user={} period={}", event.tenantId(),
                    event.userId(), event.period(), ex);
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleSettlement(LotteryIssueSettledEvent event) {
        try {
            withActiveOwner(event.tenantId(), event.userId(), () ->
                    autoProxyService.runAfterSettlement(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("结算后自动托排期失败 tenant={} user={} period={}", event.tenantId(),
                    event.userId(), event.period(), ex);
        }
    }

    private void withActiveOwner(Long tenantId, Long userId, Runnable schedule) {
        TenantUtils.execute(tenantId, () -> transactionTemplate.executeWithoutResult(status -> {
            if (DataPermissionUtils.executeIgnore(() -> lotteryConfigMapper.lockActiveOwner(tenantId, userId)) != null) {
                schedule.run();
            }
        }));
    }

}
