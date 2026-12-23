package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class LotteryIssueOpenedListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(LotteryIssueOpenedListener.class);

    private final LotteryAutoProxyService autoProxyService;
    private final LotteryPlayerFollowService playerFollowService;
    private final LotteryMartingaleService martingaleService;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handle(LotteryIssueOpenedEvent event) {
        try {
            TenantUtils.execute(event.tenantId(), () -> martingaleService.schedule(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("倍投计划排期失败 tenant={} user={} period={}", event.tenantId(), event.userId(), event.period(), ex);
        }
        try {
            TenantUtils.execute(event.tenantId(), () -> playerFollowService.schedule(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("玩家跟单排期失败 tenant={} user={} period={}", event.tenantId(), event.userId(), event.period(), ex);
        }
        try {
            TenantUtils.execute(event.tenantId(), () -> autoProxyService.run(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("自动托执行失败 tenant={} user={} period={}", event.tenantId(), event.userId(), event.period(), ex);
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleRoomStarted(LotteryRoomStartedEvent event) {
        try {
            TenantUtils.execute(event.tenantId(), () -> autoProxyService.runNow(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("房间启动后自动托排期失败 tenant={} user={} period={}", event.tenantId(),
                    event.userId(), event.period(), ex);
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleSettlement(LotteryIssueSettledEvent event) {
        try {
            TenantUtils.execute(event.tenantId(), () ->
                    martingaleService.handleSettlement(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("倍投计划结算推进失败 tenant={} user={} period={}", event.tenantId(),
                    event.userId(), event.period(), ex);
        }
        try {
            TenantUtils.execute(event.tenantId(), () ->
                    autoProxyService.runAfterSettlement(event.userId(), event.period()));
        } catch (RuntimeException ex) {
            LOGGER.error("结算后自动托排期失败 tenant={} user={} period={}", event.tenantId(),
                    event.userId(), event.period(), ex);
        }
    }

}
