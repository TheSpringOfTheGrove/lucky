package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** 根据会员的吃码设置，将新订单分配到本地或真实盘口。 */
@Service
public class LotteryMarketRoutingPolicy {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    public List<Allocation> allocate(MemberDO member, List<BetItemDO> items) {
        List<Allocation> result = new ArrayList<>(items.size());
        boolean eatEnabled = Boolean.TRUE.equals(member.getEatEnabled());
        for (BetItemDO item : items) {
            BigDecimal amount = item.getAmount() == null ? ZERO : item.getAmount().setScale(2, RoundingMode.HALF_UP);
            BigDecimal localAmount = eatEnabled ? amount : ZERO;
            BigDecimal marketAmount = eatEnabled ? ZERO : amount;
            String routeType = localAmount.signum() == 0 ? "REAL_MARKET" : "LOCAL_EAT";
            result.add(new Allocation(item, localAmount, marketAmount, routeType));
        }
        return result;
    }

    public record Allocation(BetItemDO item, BigDecimal localAmount, BigDecimal marketAmount, String routeType) {}
}
