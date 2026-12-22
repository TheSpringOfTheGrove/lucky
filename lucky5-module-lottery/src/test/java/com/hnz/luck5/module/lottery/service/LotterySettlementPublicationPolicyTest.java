package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class LotterySettlementPublicationPolicyTest {

    @Test
    void systemHistoricalBackfillDoesNotPublishRoomArtifacts() {
        assertThat(LotteryServiceImpl.shouldPublishSettlementArtifacts("system", false, null)).isFalse();
    }

    @Test
    void liveEmptyPeriodStillPublishesZeroPayoutSummary() {
        assertThat(LotteryServiceImpl.shouldPublishSettlementArtifacts(
                "system", false, LocalDateTime.now())).isTrue();
    }

    @Test
    void periodsWithOrdersAndManualSettlementsStillPublish() {
        assertThat(LotteryServiceImpl.shouldPublishSettlementArtifacts("system", true, null)).isTrue();
        assertThat(LotteryServiceImpl.shouldPublishSettlementArtifacts("admin", false, null)).isTrue();
    }

    @Test
    void bossModeOrdersSkipAbsentRoutesButMarketAndLegacyOrdersStillReconcile() {
        OrderDO order = new OrderDO();
        order.setDeliveryMode("LOCAL_ONLY");
        assertThat(LotteryServiceImpl.requiresRouteSettlement(order)).isFalse();
        order.setDeliveryMode("LOCAL_EAT");
        assertThat(LotteryServiceImpl.requiresRouteSettlement(order)).isTrue();
        order.setDeliveryMode("MARKET_ADAPTER");
        assertThat(LotteryServiceImpl.requiresRouteSettlement(order)).isTrue();
        order.setDeliveryMode(null);
        assertThat(LotteryServiceImpl.requiresRouteSettlement(order)).isTrue();
    }

    @Test
    void ordersBeforeFlowClearDoNotRepopulateClearedStatistics() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 22, 8, 0);
        MemberDO member = new MemberDO();
        member.setFlowClearedAt(clearedAt);
        OrderDO oldOrder = new OrderDO();
        oldOrder.setCreateTime(clearedAt.minusSeconds(1));
        OrderDO newOrder = new OrderDO();
        newOrder.setCreateTime(clearedAt);

        assertThat(LotteryServiceImpl.countsTowardCurrentFlow(member, oldOrder)).isFalse();
        assertThat(LotteryServiceImpl.countsTowardCurrentFlow(member, newOrder)).isTrue();
    }
}
