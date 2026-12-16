package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.dataobject.RebateRecordDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryRebateCalculatorTest {

    private final LotteryRebateCalculator calculator = new LotteryRebateCalculator();

    @Test
    void skipsHistoryOnlyWhenEveryPlayerAndPullerRateIsZero() {
        MemberDO member = member(null);
        member.setNormalRate(BigDecimal.ZERO);
        member.setLhhRate(BigDecimal.ZERO);
        member.setPartnerNormalRate(BigDecimal.ZERO);
        member.setPartnerLhhRate(BigDecimal.ZERO);
        assertThat(calculator.hasAnyConfiguredRate(member)).isFalse();

        member.setPartnerLhhRate(new BigDecimal("0.5"));
        assertThat(calculator.hasAnyConfiguredRate(member)).isTrue();
    }

    @Test
    void calculatesNormalAndDragonRebatesSeparatelyAndSubtractsPaidBases() {
        MemberDO member = member(null);
        OrderDO normal = order("O-1", LocalDateTime.now());
        OrderDO dragon = order("O-2", LocalDateTime.now());
        RebateRecordDO paid = rebate("20", "10", LocalDateTime.now());

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(normal, dragon),
                Map.of("O-1", List.of(item("普通", "100")), "O-2", List.of(item("龙虎", "50"))),
                List.of(paid), true);

        assertThat(result.normalBet()).isEqualByComparingTo("100.00");
        assertThat(result.dragonBet()).isEqualByComparingTo("50.00");
        assertThat(result.pendingNormalBet()).isEqualByComparingTo("80.00");
        assertThat(result.pendingDragonBet()).isEqualByComparingTo("40.00");
        assertThat(result.normalAmount()).isEqualByComparingTo("0.80");
        assertThat(result.dragonAmount()).isEqualByComparingTo("0.80");
        assertThat(result.totalAmount()).isEqualByComparingTo("1.60");
    }

    @Test
    void calculatesFromPreAggregatedBasesWithoutMaterializingBetItems() {
        MemberDO member = member(null);
        RebateRecordDO paid = rebate("20", "10", LocalDateTime.now());

        LotteryRebateCalculator.RebateResult result = calculator.calculateFromTotals(member,
                new BigDecimal("100"), new BigDecimal("50"), List.of(paid));

        assertThat(result.pendingNormalBet()).isEqualByComparingTo("80.00");
        assertThat(result.pendingDragonBet()).isEqualByComparingTo("40.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("1.60");
    }

    @Test
    void routesDragonBetsToNormalRateWhenSeparateSwitchIsOff() {
        MemberDO member = member(null);
        OrderDO order = order("O-1", LocalDateTime.now());
        order.setAmount(new BigDecimal("50"));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(order),
                Map.of(), List.of(), false);

        assertThat(result.normalBet()).isEqualByComparingTo("50.00");
        assertThat(result.dragonBet()).isEqualByComparingTo("0.00");
        assertThat(result.normalAmount()).isEqualByComparingTo("0.50");
        assertThat(result.dragonAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void zeroRateClaimStillConsumesItsSettledTurnover() {
        MemberDO member = member(null);
        member.setNormalRate(BigDecimal.ZERO);
        OrderDO order = order("O-1", LocalDateTime.now());
        order.setAmount(new BigDecimal("120"));
        RebateRecordDO claimed = rebate("120", "0", LocalDateTime.now());
        claimed.setNormalAmount(BigDecimal.ZERO);
        claimed.setTotalAmount(BigDecimal.ZERO);

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(order),
                Map.of(), List.of(claimed), false);

        assertThat(result.normalBet()).isEqualByComparingTo("120.00");
        assertThat(result.pendingNormalBet()).isZero();
        assertThat(result.totalAmount()).isZero();
    }

    @Test
    void calculatesPullerRebateFromThePlayersPendingBetBase() {
        MemberDO member = member(null);
        member.setPartner("拉手A");
        member.setPartnerNormalRate(new BigDecimal("0.5"));
        member.setPartnerLhhRate(new BigDecimal("1.5"));
        OrderDO normal = order("O-1", LocalDateTime.now());
        OrderDO dragon = order("O-2", LocalDateTime.now());

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(normal, dragon),
                Map.of("O-1", List.of(item("普通", "100")), "O-2", List.of(item("龙虎", "40"))),
                List.of(), true);

        assertThat(result.partnerNormalAmount()).isEqualByComparingTo("0.50");
        assertThat(result.partnerDragonAmount()).isEqualByComparingTo("0.60");
        assertThat(result.partnerTotalAmount()).isEqualByComparingTo("1.10");
        assertThat(result.combinedAmount()).isEqualByComparingTo("2.90");
    }

    @Test
    void keepsConfiguredPullerRatesInactiveUntilAPlayerHasAPuller() {
        MemberDO member = member(null);
        member.setPartner("无");
        member.setPartnerNormalRate(new BigDecimal("0.5"));
        member.setPartnerLhhRate(new BigDecimal("1.5"));
        OrderDO normal = order("O-1", LocalDateTime.now());
        OrderDO dragon = order("O-2", LocalDateTime.now());

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(normal, dragon),
                Map.of("O-1", List.of(item("普通", "100")), "O-2", List.of(item("龙虎", "40"))),
                List.of(), true);

        assertThat(result.partnerNormalAmount()).isZero();
        assertThat(result.partnerDragonAmount()).isZero();
        assertThat(result.partnerTotalAmount()).isZero();
    }

    @Test
    void ignoresOrdersAndRebatesBeforeFlowClearTime() {
        LocalDateTime clearedAt = LocalDateTime.now();
        MemberDO member = member(clearedAt);
        OrderDO oldOrder = order("OLD", clearedAt.minusMinutes(1));
        OrderDO newOrder = order("NEW", clearedAt.plusMinutes(1));
        oldOrder.setAmount(new BigDecimal("100"));
        newOrder.setAmount(new BigDecimal("30"));
        RebateRecordDO oldPaid = rebate("100", "0", clearedAt.minusSeconds(1));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(oldOrder, newOrder),
                Map.of(),
                List.of(oldPaid), false);

        assertThat(result.normalBet()).isEqualByComparingTo("30.00");
        assertThat(result.pendingNormalBet()).isEqualByComparingTo("30.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("0.30");
    }

    @Test
    void includesOrderCreatedBeforeClearWhenItSettlesAfterClear() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(clearedAt);
        OrderDO order = order("LATE-SETTLEMENT", clearedAt.minusMinutes(10));
        order.setSettledAt(clearedAt.plusMinutes(1));
        order.setAmount(new BigDecimal("100"));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(order),
                Map.of(), List.of(), false);

        assertThat(result.normalBet()).isEqualByComparingTo("100.00");
        assertThat(result.pendingNormalBet()).isEqualByComparingTo("100.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("1.00");
    }

    @Test
    void claimingSettledFlowDoesNotConsumeAnUnsettledOrderThatSettlesLater() {
        LocalDateTime firstClear = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(firstClear);
        OrderDO settled = order("SETTLED", firstClear.minusMinutes(10));
        settled.setSettledAt(firstClear.plusMinutes(1));
        settled.setAmount(new BigDecimal("100"));
        OrderDO pending = pendingOrder("PENDING", firstClear.minusMinutes(5), "50");

        LotteryRebateCalculator.RebateResult first = calculator.calculate(member, List.of(settled, pending),
                Map.of(), List.of(), false);
        assertThat(first.pendingNormalBet()).isEqualByComparingTo("100.00");

        RebateRecordDO firstClaim = rebate("100", "0", firstClear.plusMinutes(2));
        LocalDateTime secondClear = firstClear.plusMinutes(3);
        member.setFlowClearedAt(secondClear);
        pending.setStatus("未中奖");
        pending.setSettledAt(secondClear.plusMinutes(1));

        LotteryRebateCalculator.RebateResult second = calculator.calculate(member, List.of(settled, pending),
                Map.of(), List.of(firstClaim), false);

        assertThat(second.normalBet()).isEqualByComparingTo("50.00");
        assertThat(second.pendingNormalBet()).isEqualByComparingTo("50.00");
        assertThat(second.totalAmount()).isEqualByComparingTo("0.50");
    }

    @Test
    void repeatedZeroClaimsDoNotLoseAnOrderThatSettlesAfterTheLatestClear() {
        LocalDateTime firstClear = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(firstClear);
        OrderDO pending = pendingOrder("PENDING", firstClear.minusMinutes(5), "70");

        assertThat(calculator.calculate(member, List.of(pending), Map.of(), List.of(), false).totalAmount()).isZero();
        member.setFlowClearedAt(firstClear.plusMinutes(1));
        assertThat(calculator.calculate(member, List.of(pending), Map.of(), List.of(), false).totalAmount()).isZero();
        member.setFlowClearedAt(firstClear.plusMinutes(2));
        assertThat(calculator.calculate(member, List.of(pending), Map.of(), List.of(), false).totalAmount()).isZero();

        pending.setStatus("未中奖");
        pending.setSettledAt(firstClear.plusMinutes(3));
        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(pending),
                Map.of(), List.of(), false);

        assertThat(result.pendingNormalBet()).isEqualByComparingTo("70.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("0.70");
    }

    @Test
    void settledAndClaimedBeforeClearCannotBeRebatedAgain() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 10);
        MemberDO member = member(clearedAt);
        OrderDO order = order("OLD", clearedAt.minusMinutes(20));
        order.setSettledAt(clearedAt.minusMinutes(10));
        order.setAmount(new BigDecimal("100"));
        RebateRecordDO claimed = rebate("100", "0", clearedAt.minusMinutes(5));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(order),
                Map.of(), List.of(claimed), false);

        assertThat(result.normalBet()).isZero();
        assertThat(result.pendingNormalBet()).isZero();
        assertThat(result.totalAmount()).isZero();
    }

    @Test
    void cancelledOrderNeverParticipatesInRebate() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(clearedAt);
        OrderDO cancelled = order("CANCELLED", clearedAt.plusMinutes(1));
        cancelled.setStatus("已退码");
        cancelled.setAmount(new BigDecimal("100"));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(cancelled),
                Map.of(), List.of(), false);

        assertThat(result.normalBet()).isZero();
        assertThat(result.totalAmount()).isZero();
    }

    @Test
    void autoProxyOrderNeverParticipatesForARealMember() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(clearedAt);
        OrderDO autoProxy = order("AUTO", clearedAt.plusMinutes(1));
        autoProxy.setOrderType("AUTO_PROXY");
        autoProxy.setAmount(new BigDecimal("100"));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(autoProxy),
                Map.of(), List.of(), false);

        assertThat(result.normalBet()).isZero();
        assertThat(result.totalAmount()).isZero();
    }

    @Test
    void existingRebateRecordPreventsDuplicatePayment() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(clearedAt);
        OrderDO order = order("SETTLED", clearedAt.minusMinutes(5));
        order.setSettledAt(clearedAt.plusMinutes(1));
        order.setAmount(new BigDecimal("100"));
        RebateRecordDO claimed = rebate("100", "0", clearedAt.plusMinutes(2));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(order),
                Map.of(), List.of(claimed), false);

        assertThat(result.normalBet()).isEqualByComparingTo("100.00");
        assertThat(result.pendingNormalBet()).isZero();
        assertThat(result.totalAmount()).isZero();
    }

    @Test
    void legacySettledOrderWithoutSettledAtFallsBackToCreateTime() {
        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 0);
        MemberDO member = member(clearedAt);
        OrderDO legacy = order("LEGACY", clearedAt.plusMinutes(1));
        legacy.setSettledAt(null);
        legacy.setAmount(new BigDecimal("25"));

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(legacy),
                Map.of(), List.of(), false);

        assertThat(result.pendingNormalBet()).isEqualByComparingTo("25.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("0.25");
    }

    @Test
    void automaticBotNeverParticipatesInRebate() {
        MemberDO member = member(null);
        member.setMemberType("BOT");
        member.setAutoProxy(true);
        OrderDO order = order("O-1", LocalDateTime.now());
        order.setOrderType("AUTO_PROXY");

        LotteryRebateCalculator.RebateResult result = calculator.calculate(member, List.of(order),
                Map.of("O-1", List.of(item("普通", "100"))), List.of(), true);

        assertThat(result.totalAmount()).isZero();
        assertThat(result.normalBet()).isZero();
        assertThat(result.dragonBet()).isZero();
    }

    private MemberDO member(LocalDateTime clearedAt) {
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setNormalRate(new BigDecimal("1"));
        member.setLhhRate(new BigDecimal("2"));
        member.setFlowClearedAt(clearedAt);
        return member;
    }

    private OrderDO order(String id, LocalDateTime createdAt) {
        OrderDO order = new OrderDO();
        order.setId(id);
        order.setMemberId("M-1");
        order.setStatus("已中奖");
        order.setCreateTime(createdAt);
        order.setSettledAt(createdAt);
        return order;
    }

    private OrderDO pendingOrder(String id, LocalDateTime createdAt, String amount) {
        OrderDO order = order(id, createdAt);
        order.setStatus("未开奖");
        order.setSettledAt(null);
        order.setAmount(new BigDecimal(amount));
        return order;
    }

    private BetItemDO item(String play, String amount) {
        BetItemDO item = new BetItemDO();
        item.setPlay(play);
        item.setAmount(new BigDecimal(amount));
        return item;
    }

    private RebateRecordDO rebate(String normalBet, String dragonBet, LocalDateTime createdAt) {
        RebateRecordDO record = new RebateRecordDO();
        record.setMemberId("M-1");
        record.setNormalBet(new BigDecimal(normalBet));
        record.setDragonBet(new BigDecimal(dragonBet));
        record.setCreateTime(createdAt);
        return record;
    }

}
