package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryMarketRoutingPolicyTest {

    private final LotteryMarketRoutingPolicy policy = new LotteryMarketRoutingPolicy();

    @Test
    void routesEverythingToOwnerMarketWhenPlayerDoesNotEat() {
        MemberDO member = member(false);

        List<LotteryMarketRoutingPolicy.Allocation> result = policy.allocate(member,
                List.of(item("二定位", "X65X", "20")));

        assertThat(result).singleElement().satisfies(allocation -> {
            assertThat(allocation.localAmount()).isEqualByComparingTo("0.00");
            assertThat(allocation.marketAmount()).isEqualByComparingTo("20.00");
            assertThat(allocation.routeType()).isEqualTo("REAL_MARKET");
        });
    }

    @Test
    void routesEveryItemLocallyWhenPlayerIsMarkedToEat() {
        MemberDO member = member(true);
        List<BetItemDO> items = List.of(
                item("二定位", "X65X", "30"),
                item("二定位", "X66X", "40"));

        List<LotteryMarketRoutingPolicy.Allocation> result = policy.allocate(member, items);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).localAmount()).isEqualByComparingTo("30.00");
        assertThat(result.get(0).marketAmount()).isEqualByComparingTo("0.00");
        assertThat(result.get(1).localAmount()).isEqualByComparingTo("40.00");
        assertThat(result.get(1).marketAmount()).isEqualByComparingTo("0.00");
        assertThat(result).allSatisfy(allocation -> assertThat(allocation.routeType()).isEqualTo("LOCAL_EAT"));
    }

    private MemberDO member(boolean eatEnabled) {
        MemberDO member = new MemberDO();
        member.setEatEnabled(eatEnabled);
        return member;
    }

    private BetItemDO item(String play, String selection, String amount) {
        BetItemDO item = new BetItemDO();
        item.setPlay(play);
        item.setSelection(selection);
        item.setAmount(new BigDecimal(amount));
        return item;
    }
}
