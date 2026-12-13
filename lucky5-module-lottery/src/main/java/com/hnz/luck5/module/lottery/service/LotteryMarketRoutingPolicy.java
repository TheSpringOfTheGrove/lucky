package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** 按玩家吃码开关，把整张真实玩家订单路由到本地或真实盘口。 */
@Service
public class LotteryMarketRoutingPolicy {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    public List<Allocation> allocate(MemberDO member, List<BetItemDO> items) {
        List<Allocation> result = new ArrayList<>(items.size());
        boolean eatEnabled = Boolean.TRUE.equals(member.getEatEnabled());
        for (BetItemDO item : items) {
            BigDecimal amount = money(item.getAmount());
            BigDecimal localAmount = eatEnabled ? amount : ZERO;
            BigDecimal marketAmount = money(amount.subtract(localAmount));
            String routeType = eatEnabled ? "LOCAL_EAT" : "REAL_MARKET";
            result.add(new Allocation(item, money(localAmount), marketAmount, routeType));
        }
        return result;
    }

    private BigDecimal value(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private BigDecimal money(BigDecimal value) {
        return value(value).setScale(2, RoundingMode.HALF_UP);
    }

    public record Allocation(BetItemDO item, BigDecimal localAmount, BigDecimal marketAmount, String routeType) {}
}
