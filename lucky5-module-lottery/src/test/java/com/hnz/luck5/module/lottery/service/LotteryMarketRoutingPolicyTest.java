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
    void routesEverySelectionLocallyWhenPlayerEats() {
        MemberDO member = member(true);
        List<BetItemDO> items = List.of(
                item("二定位", "X65X", "900.25"),
                item("二定位", "X66X", "500.75"));

        List<LotteryMarketRoutingPolicy.Allocation> result = policy.allocate(member, items);
        assertThat(result).extracting(LotteryMarketRoutingPolicy.Allocation::localAmount)
                .containsExactly(new BigDecimal("900.25"), new BigDecimal("500.75"));
        assertThat(result).allSatisfy(allocation -> {
            assertThat(allocation.marketAmount()).isEqualByComparingTo("0.00");
            assertThat(allocation.routeType()).isEqualTo("LOCAL_EAT");
        });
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
