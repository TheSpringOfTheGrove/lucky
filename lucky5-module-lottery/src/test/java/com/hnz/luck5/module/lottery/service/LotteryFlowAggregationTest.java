package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryFlowAggregationTest {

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
}
