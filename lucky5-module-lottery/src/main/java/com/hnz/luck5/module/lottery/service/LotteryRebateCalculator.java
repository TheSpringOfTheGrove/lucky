package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.BetItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.dataobject.RebateRecordDO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class LotteryRebateCalculator {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    public RebateResult empty() {
        return new RebateResult(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO);
    }

    public boolean hasAnyConfiguredRate(MemberDO member) {
        return value(member.getNormalRate()).signum() != 0
                || value(member.getLhhRate()).signum() != 0
                || value(member.getPartnerNormalRate()).signum() != 0
                || value(member.getPartnerLhhRate()).signum() != 0;
    }

    public RebateResult calculate(MemberDO member, List<OrderDO> orders,
                                  Map<String, List<BetItemDO>> itemsByOrder,
                                  List<RebateRecordDO> rebateRecords, boolean separateDragonRebate) {
        if ("BOT".equalsIgnoreCase(member.getMemberType()) || Boolean.TRUE.equals(member.getAutoProxy())) {
            return empty();
        }
        BigDecimal normalBet = ZERO;
        BigDecimal dragonBet = ZERO;
        LocalDateTime clearedAt = member.getFlowClearedAt();
        for (OrderDO order : orders) {
            if (!member.getId().equals(order.getMemberId()) || !Set.of("已中奖", "未中奖").contains(order.getStatus())
                    || "AUTO_PROXY".equals(order.getOrderType())
                    || beforeClear(rebateSettlementTime(order), clearedAt)) {
                continue;
            }
            if (!separateDragonRebate && order.getAmount() != null) {
                normalBet = normalBet.add(value(order.getAmount()));
                continue;
            }
            for (BetItemDO item : itemsByOrder.getOrDefault(order.getId(), List.of())) {
                if (separateDragonRebate && "龙虎".equals(item.getPlay())) {
                    dragonBet = dragonBet.add(value(item.getAmount()));
                } else {
                    normalBet = normalBet.add(value(item.getAmount()));
                }
            }
        }
        return calculateFromTotals(member, normalBet, dragonBet, rebateRecords);
    }

    public RebateResult calculateFromTotals(MemberDO member, BigDecimal normalBet, BigDecimal dragonBet,
                                             List<RebateRecordDO> rebateRecords) {
        if ("BOT".equalsIgnoreCase(member.getMemberType()) || Boolean.TRUE.equals(member.getAutoProxy())) {
            return empty();
        }
        normalBet = money(value(normalBet));
        dragonBet = money(value(dragonBet));
        BigDecimal usedNormalBet = ZERO;
        BigDecimal usedDragonBet = ZERO;
        LocalDateTime clearedAt = member.getFlowClearedAt();
        for (RebateRecordDO record : rebateRecords) {
            if (!member.getId().equals(record.getMemberId()) || beforeClear(record.getCreateTime(), clearedAt)) {
                continue;
            }
            usedNormalBet = usedNormalBet.add(value(record.getNormalBet()));
            usedDragonBet = usedDragonBet.add(value(record.getDragonBet()));
        }
        BigDecimal pendingNormalBet = money(normalBet.subtract(usedNormalBet).max(ZERO));
        BigDecimal pendingDragonBet = money(dragonBet.subtract(usedDragonBet).max(ZERO));
        BigDecimal normalAmount = money(pendingNormalBet.multiply(value(member.getNormalRate())).divide(HUNDRED));
        BigDecimal dragonAmount = money(pendingDragonBet.multiply(value(member.getLhhRate())).divide(HUNDRED));
        boolean hasPartner = member.getPartner() != null && !member.getPartner().isBlank()
                && !"无".equals(member.getPartner());
        BigDecimal partnerNormalAmount = hasPartner
                ? money(pendingNormalBet.multiply(value(member.getPartnerNormalRate())).divide(HUNDRED)) : ZERO;
        BigDecimal partnerDragonAmount = hasPartner
                ? money(pendingDragonBet.multiply(value(member.getPartnerLhhRate())).divide(HUNDRED)) : ZERO;
        return new RebateResult(money(normalBet), money(dragonBet), pendingNormalBet, pendingDragonBet,
                normalAmount, dragonAmount, money(normalAmount.add(dragonAmount)), partnerNormalAmount,
                partnerDragonAmount, money(partnerNormalAmount.add(partnerDragonAmount)));
    }

    private LocalDateTime rebateSettlementTime(OrderDO order) {
        // Current orders always persist settledAt. Fall back to createTime only for legacy settled rows
        // so an older database cannot lose all rebate eligibility merely because that column is null.
        return order.getSettledAt() != null ? order.getSettledAt() : order.getCreateTime();
    }

    private boolean beforeClear(LocalDateTime occurredAt, LocalDateTime clearedAt) {
        return clearedAt != null && occurredAt != null && occurredAt.isBefore(clearedAt);
    }

    private BigDecimal value(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    public record RebateResult(BigDecimal normalBet, BigDecimal dragonBet, BigDecimal pendingNormalBet,
                               BigDecimal pendingDragonBet, BigDecimal normalAmount, BigDecimal dragonAmount,
                               BigDecimal totalAmount, BigDecimal partnerNormalAmount,
                               BigDecimal partnerDragonAmount, BigDecimal partnerTotalAmount) {

        public BigDecimal combinedAmount() {
            return totalAmount.add(partnerTotalAmount);
        }
    }

}
