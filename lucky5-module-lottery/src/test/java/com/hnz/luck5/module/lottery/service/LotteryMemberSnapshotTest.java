package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.AmountRecordDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.mysql.AmountRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.BalanceLedgerMapper;
import com.hnz.luck5.module.lottery.dal.mysql.DrawMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OrderMapper;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LotteryMemberSnapshotTest {

    @Mock
    private MemberMapper memberMapper;
    @Mock
    private AmountRecordMapper amountRecordMapper;
    @Mock
    private OrderMapper orderMapper;
    @Mock
    private DrawMapper drawMapper;
    @Mock
    private BalanceLedgerMapper balanceLedgerMapper;

    private LotteryServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        service = new LotteryServiceImpl();
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(service, "amountRecordMapper", amountRecordMapper);
        ReflectionTestUtils.setField(service, "orderMapper", orderMapper);
        ReflectionTestUtils.setField(service, "drawMapper", drawMapper);
        ReflectionTestUtils.setField(service, "balanceLedgerMapper", balanceLedgerMapper);
        ReflectionTestUtils.setField(service, "rebateCalculator", new LotteryRebateCalculator());
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    void snapshotExposesImmediateBetTotalsWithoutRecalculatingSettlement() {
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setBalance(new BigDecimal("75.00"));
        member.setTotalBet(new BigDecimal("125.50"));
        member.setProfitLoss(new BigDecimal("-25.00"));
        member.setStatus("ONLINE");
        member.setLastSeenAt(LocalDateTime.now());
        member.setVersion(3);
        when(memberMapper.selectList(any())).thenReturn(List.of(member));

        List<Map<String, Object>> snapshots = service.getMemberSnapshots();

        assertThat(snapshots).singleElement().satisfies(snapshot -> {
            assertThat(snapshot.get("id")).isEqualTo("M-1");
            assertThat(snapshot.get("balance")).isEqualTo(new BigDecimal("75.00"));
            assertThat(snapshot.get("totalBet")).isEqualTo(new BigDecimal("125.50"));
            assertThat(snapshot.get("profitLoss")).isEqualTo(new BigDecimal("-25.00"));
            assertThat(snapshot.get("status")).isEqualTo("在线");
            assertThat(snapshot.get("version")).isEqualTo(3);
        });
    }

    @Test
    void snapshotTreatsStalePresenceAsOfflineEvenWhenLegacyStatusSaysOnline() {
        MemberDO member = new MemberDO();
        member.setId("M-2");
        member.setStatus("在线");
        member.setLastSeenAt(LocalDateTime.now().minusMinutes(2));
        when(memberMapper.selectList(any())).thenReturn(List.of(member));

        assertThat(service.getMemberSnapshots()).singleElement()
                .satisfies(snapshot -> assertThat(snapshot.get("status")).isEqualTo("离线"));
    }

    @Test
    void statisticsExposeRequestedRangeAggregates() {
        when(memberMapper.selectMemberStatistics(eq(1L), eq(1L), any(LocalDateTime.class),
                any(LocalDateTime.class))).thenReturn(List.of(Map.of(
                "member_id", "M-3",
                "total_bet", new BigDecimal("88.50"),
                "profit_loss", new BigDecimal("12.25"))));

        assertThat(service.getMemberStatistics(1)).singleElement().satisfies(snapshot -> {
            assertThat(snapshot.get("id")).isEqualTo("M-3");
            assertThat(snapshot.get("totalBet")).isEqualTo(new BigDecimal("88.50"));
            assertThat(snapshot.get("profitLoss")).isEqualTo(new BigDecimal("12.25"));
        });
    }

    @Test
    void statisticsUseActiveMarketSessionRanges() {
        when(memberMapper.selectMemberStatistics(eq(1L), eq(1L), any(LocalDateTime.class),
                any(LocalDateTime.class))).thenReturn(List.of());
        LocalDateTime now = LocalDateTime.now();
        LocalDate businessDate = now.toLocalTime().isBefore(LocalTime.of(8, 0))
                ? now.toLocalDate().minusDays(1) : now.toLocalDate();

        service.getMemberStatistics(1);
        service.getMemberStatistics(2);
        service.getMemberStatistics(3);

        ArgumentCaptor<LocalDateTime> startCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> endCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(memberMapper, times(3)).selectMemberStatistics(eq(1L), eq(1L), startCaptor.capture(),
                endCaptor.capture());
        assertThat(startCaptor.getAllValues()).containsExactly(
                businessDate.atTime(8, 0),
                businessDate.minusDays(1).atTime(8, 0),
                businessDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)).atTime(8, 0));
        assertThat(endCaptor.getAllValues()).containsExactly(
                businessDate.plusDays(1).atTime(5, 0),
                businessDate.atTime(5, 0),
                businessDate.plusDays(1).atTime(5, 0));
    }

    @Test
    void memberDetailsUseSelectedRangeRowsForSummaryAndLists() {
        MemberDO member = new MemberDO();
        member.setId("M-4");
        member.setUserId(1L);
        member.setName("晓远");
        member.setBalance(new BigDecimal("31932.80"));
        member.setMemberType("REAL");
        when(memberMapper.selectById("M-4")).thenReturn(member);

        when(amountRecordMapper.selectList(any())).thenReturn(List.of(
                memberAmount(member, "A-1", "上分", "100.10", "已通过"),
                memberAmount(member, "A-2", "上分", "0.20", "已通过"),
                memberAmount(member, "A-3", "下分", "30.25", "已通过"),
                memberAmount(member, "A-4", "下分", "-5.05", "已通过"),
                memberAmount(member, "A-5", "上分", "40", "待审核"),
                memberAmount(member, "A-6", "下分", "30", "已拒绝"),
                memberAmount(member, "A-7", "返水", "50", "已通过")));

        OrderDO order = new OrderDO();
        order.setId("O-1");
        order.setUserId(1L);
        order.setMemberId("M-4");
        order.setMemberName("晓远");
        order.setPeriod("20261220060");
        order.setContent("123各1");
        order.setAmount(new BigDecimal("100"));
        order.setWin(new BigDecimal("120"));
        order.setStatus("已中奖");
        order.setOrderType("PLAYER");
        order.setItemCount(1);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(drawMapper.selectList(any())).thenReturn(List.of());
        when(balanceLedgerMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.getMemberDetails("M-4", 2);

        assertThat(result.get("timeType")).isEqualTo(2);
        assertThat(result.get("balance")).isEqualTo(new BigDecimal("31932.80"));
        assertThat(result.get("totalBet")).isEqualTo(new BigDecimal("100.00"));
        assertThat(result.get("profitLoss")).isEqualTo(new BigDecimal("20.00"));
        assertThat(result.get("amountSummary")).isEqualTo(Map.of(
                "topup", new BigDecimal("100.30"), "withdraw", new BigDecimal("35.30")));
        assertThat((List<?>) result.get("amountRecords")).hasSize(7);
        assertThat((List<?>) result.get("orders")).hasSize(1);
    }

    @Test
    void memberDetailsSupportAllHistoryAsDefaultRange() {
        MemberDO member = new MemberDO();
        member.setId("M-5");
        member.setUserId(1L);
        member.setName("全部玩家");
        member.setBalance(new BigDecimal("500.00"));
        member.setMemberType("REAL");
        when(memberMapper.selectById("M-5")).thenReturn(member);
        when(amountRecordMapper.selectList(any())).thenReturn(List.of());
        when(orderMapper.selectList(any())).thenReturn(List.of());
        when(balanceLedgerMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.getMemberDetails("M-5", 0);

        assertThat(result.get("timeType")).isEqualTo(0);
        assertThat(result.get("balance")).isEqualTo(new BigDecimal("500.00"));
        assertThat(result.get("totalBet")).isEqualTo(new BigDecimal("0.00"));
        assertThat(result.get("profitLoss")).isEqualTo(new BigDecimal("0.00"));
        assertThat(result.get("amountSummary")).isEqualTo(Map.of(
                "topup", new BigDecimal("0.00"), "withdraw", new BigDecimal("0.00")));
    }

    private AmountRecordDO memberAmount(MemberDO member, String id, String type, String amount, String status) {
        AmountRecordDO record = new AmountRecordDO();
        record.setId(id);
        record.setUserId(member.getUserId());
        record.setMemberId(member.getId());
        record.setMemberName(member.getName());
        record.setType(type);
        record.setAmount(new BigDecimal(amount));
        record.setStatus(status);
        return record;
    }
}
