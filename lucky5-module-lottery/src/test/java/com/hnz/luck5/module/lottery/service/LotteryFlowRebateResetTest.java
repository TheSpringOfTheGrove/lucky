package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.dataobject.RebateRecordDO;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OrderMapper;
import com.hnz.luck5.module.lottery.dal.mysql.RebateRecordMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LotteryFlowRebateResetTest {

    @Test
    void compactFlowSnapshotIsReducedToTotalsWithoutExpandingBetItems() {
        LotteryServiceImpl service = new LotteryServiceImpl();
        BetItemDO snapshot = new BetItemDO();
        snapshot.setPlay("JSON快照");
        snapshot.setSnapshotJson("""
                {"normalBetAmount":100.20,"dragonBetAmount":40.30,"items":"not-needed"}
                """);

        Object totals = ReflectionTestUtils.invokeMethod(service, "flowBetTotals", snapshot);

        BigDecimal normalBet = ReflectionTestUtils.invokeMethod(totals, "normalBet");
        BigDecimal dragonBet = ReflectionTestUtils.invokeMethod(totals, "dragonBet");
        assertThat(normalBet).isEqualByComparingTo("100.20");
        assertThat(dragonBet).isEqualByComparingTo("40.30");
    }

    @Test
    void legacyCompactFlowSnapshotIsReducedOneEntryAtATime() {
        LotteryServiceImpl service = new LotteryServiceImpl();
        BetItemDO snapshot = new BetItemDO();
        snapshot.setPlay("JSON快照");
        snapshot.setSnapshotJson("""
                {"items":[
                  {"play":"普通","amount":10.10},
                  {"play":"龙虎","amount":20.20},
                  {"play":"普通","amount":30.30}
                ]}
                """);

        Object totals = ReflectionTestUtils.invokeMethod(service, "flowBetTotals", snapshot);

        BigDecimal normalBet = ReflectionTestUtils.invokeMethod(totals, "normalBet");
        BigDecimal dragonBet = ReflectionTestUtils.invokeMethod(totals, "dragonBet");
        assertThat(normalBet).isEqualByComparingTo("40.40");
        assertThat(dragonBet).isEqualByComparingTo("20.20");
    }

    @Test
    void flowRebateResetsAccumulatedFlowSoTheNextBetStartsFromZero() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(),
                "flow-rebate-reset-member-test"), MemberDO.class);
        LotteryServiceImpl service = new LotteryServiceImpl();
        MemberMapper memberMapper = mock(MemberMapper.class);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        when(memberMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setUserId(7L);
        member.setTotalBet(new BigDecimal("4581.70"));
        member.setVersion(3);

        LocalDateTime beforeReset = LocalDateTime.now();
        ReflectionTestUtils.invokeMethod(service, "resetAccumulatedFlow", member);

        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
        assertThat(member.getFlowClearedAt()).isAfterOrEqualTo(beforeReset);
        assertThat(member.getVersion()).isEqualTo(4);
        verify(memberMapper).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void memberRebateQueryUsesSettlementBoundaryWithLegacyCreateTimeFallback() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration,
                "flow-rebate-order-boundary-test"), OrderDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration,
                "flow-rebate-record-boundary-test"), RebateRecordDO.class);
        LotteryServiceImpl service = new LotteryServiceImpl();
        OrderMapper orderMapper = mock(OrderMapper.class);
        RebateRecordMapper rebateRecordMapper = mock(RebateRecordMapper.class);
        ReflectionTestUtils.setField(service, "orderMapper", orderMapper);
        ReflectionTestUtils.setField(service, "rebateRecordMapper", rebateRecordMapper);
        ReflectionTestUtils.setField(service, "rebateCalculator", new LotteryRebateCalculator());
        when(orderMapper.selectList(any())).thenReturn(java.util.List.of());
        when(rebateRecordMapper.selectList(any())).thenReturn(java.util.List.of());

        LocalDateTime clearedAt = LocalDateTime.of(2026, 12, 16, 12, 44, 44);
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setUserId(15L);
        member.setFlowClearedAt(clearedAt);

        ReflectionTestUtils.invokeMethod(service, "calculateMemberRebate", member, false, false, false);

        ArgumentCaptor<LambdaQueryWrapper<OrderDO>> queryCaptor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(orderMapper).selectList(queryCaptor.capture());
        String sql = queryCaptor.getValue().getSqlSegment();
        assertThat(sql).contains("settled_at").contains("create_time").contains("IS NULL");
        assertThat(queryCaptor.getValue().getParamNameValuePairs().values())
                .contains(clearedAt, clearedAt);
    }
}
