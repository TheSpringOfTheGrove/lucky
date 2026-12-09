package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.module.lottery.dal.dataobject.*;
import com.hnz.luck5.module.lottery.dal.mysql.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class LotteryMemberDeletionGuard {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final Set<String> UNCERTAIN_MARKET_STATUSES = Set.of(
            "PENDING", "SUBMITTING", "RETRY", "UNKNOWN", "VERIFYING", "MANUAL_REVIEW",
            "CANCEL_REQUESTED", "CANCEL_PENDING", "CANCEL_FAILED");

    private final MemberMapper memberMapper;
    private final SystemStateMapper systemStateMapper;
    private final IssueMapper issueMapper;
    private final OrderMapper orderMapper;
    private final AmountRecordMapper amountRecordMapper;
    private final RebateRecordMapper rebateRecordMapper;
    private final PlayerFollowMapper playerFollowMapper;
    private final PlayerFollowExecutionMapper playerFollowExecutionMapper;
    private final AutoProxyExecutionMapper autoProxyExecutionMapper;

    public DeletionCheck check(Long userId, String memberId, boolean lock) {
        // Keep the established owner-state -> member lock order used by betting, rebates and cancellation.
        // Reversing it here can deadlock a deletion against a concurrent finance operation.
        SystemStateDO state = DataPermissionUtils.executeIgnore(() -> systemStateMapper.selectOne(
                new LambdaQueryWrapper<SystemStateDO>().eq(SystemStateDO::getUserId, userId)
                        .last(lock ? "LIMIT 1 FOR UPDATE" : "LIMIT 1")));
        MemberDO member = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                        .eq(MemberDO::getId, memberId).last(lock ? "LIMIT 1 FOR UPDATE" : "LIMIT 1")));
        if (member == null) return DeletionCheck.missing();

        List<String> reasons = new ArrayList<>();
        IssueDO openIssue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getStatus, "OPEN").isNotNull(IssueDO::getOpenedAt)
                        .orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
        // Either source can briefly lead the other during issue transitions. Deletion is destructive, so the
        // conservative choice is to treat either an open room flag or a formally opened issue as active play.
        boolean roomOpen = (state != null && Boolean.TRUE.equals(state.getRoomOpen())) || openIssue != null;
        if (roomOpen) reasons.add("当前正在开盘，请先关闭房间");

        List<OrderDO> unresolved = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(
                new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, userId)
                        .eq(OrderDO::getMemberId, memberId).eq(OrderDO::getStatus, "未开奖")));
        if (!unresolved.isEmpty()) reasons.add("有 " + unresolved.size() + " 笔订单尚未结算");

        long uncertainMarketOrders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectCount(
                new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, userId)
                        .eq(OrderDO::getMemberId, memberId).in(OrderDO::getMarketStatus, UNCERTAIN_MARKET_STATUSES)));
        if (uncertainMarketOrders > 0) reasons.add("有 " + uncertainMarketOrders + " 笔盘口订单仍在确认或退码处理中");

        long pendingAmounts = DataPermissionUtils.executeIgnore(() -> amountRecordMapper.selectCount(
                new LambdaQueryWrapper<AmountRecordDO>().eq(AmountRecordDO::getUserId, userId)
                        .eq(AmountRecordDO::getMemberId, memberId).eq(AmountRecordDO::getStatus, "待审核")));
        if (pendingAmounts > 0) reasons.add("有 " + pendingAmounts + " 条上下分申请待审核");

        BigDecimal balance = money(member.getBalance());
        if (balance.signum() != 0) reasons.add("余额为 " + balance.stripTrailingZeros().toPlainString() + "，请先处理至 0");

        BigDecimal pendingRebateBet = pendingRebateBet(userId, member);
        BigDecimal linkedPartnerRebateBet = pendingPartnerRebateBet(userId, member);
        pendingRebateBet = money(pendingRebateBet.add(linkedPartnerRebateBet));
        if (pendingRebateBet.signum() > 0) reasons.add("尚有未发放返水，请先完成一键返水");

        long runningTasks = DataPermissionUtils.executeIgnore(() -> autoProxyExecutionMapper.selectCount(
                new LambdaQueryWrapper<AutoProxyExecutionDO>().eq(AutoProxyExecutionDO::getUserId, userId)
                        .eq(AutoProxyExecutionDO::getMemberId, memberId).eq(AutoProxyExecutionDO::getStatus, "RUNNING")));
        if (runningTasks > 0) reasons.add("自动托任务正在执行，请稍后重试");

        return new DeletionCheck(member, reasons, roomOpen, unresolved.size(), uncertainMarketOrders,
                pendingAmounts, runningTasks, balance, pendingRebateBet);
    }

    public void stopDependentTasks(Long userId, MemberDO member) {
        LocalDateTime now = LocalDateTime.now();
        DataPermissionUtils.executeIgnore(() -> playerFollowMapper.update(null,
                new LambdaUpdateWrapper<PlayerFollowDO>().eq(PlayerFollowDO::getUserId, userId)
                        .eq(PlayerFollowDO::getMemberId, member.getId()).eq(PlayerFollowDO::getEnabled, true)
                        .set(PlayerFollowDO::getEnabled, false).set(PlayerFollowDO::getStoppedAt, now)));
        DataPermissionUtils.executeIgnore(() -> playerFollowExecutionMapper.update(null,
                new LambdaUpdateWrapper<PlayerFollowExecutionDO>().eq(PlayerFollowExecutionDO::getUserId, userId)
                        .eq(PlayerFollowExecutionDO::getMemberId, member.getId())
                        .eq(PlayerFollowExecutionDO::getStatus, "SCHEDULED")
                        .set(PlayerFollowExecutionDO::getStatus, "SKIPPED")
                        .set(PlayerFollowExecutionDO::getError, "会员已删除")
                        .set(PlayerFollowExecutionDO::getCompletedAt, now)));
        DataPermissionUtils.executeIgnore(() -> autoProxyExecutionMapper.update(null,
                new LambdaUpdateWrapper<AutoProxyExecutionDO>().eq(AutoProxyExecutionDO::getUserId, userId)
                        .eq(AutoProxyExecutionDO::getMemberId, member.getId())
                        .eq(AutoProxyExecutionDO::getStatus, "SCHEDULED")
                        .set(AutoProxyExecutionDO::getStatus, "SKIPPED")
                        .set(AutoProxyExecutionDO::getError, "会员已删除")
                        .set(AutoProxyExecutionDO::getCompletedAt, now)));
        memberMapper.update(null, new LambdaUpdateWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                .eq(MemberDO::getId, member.getId()).set(MemberDO::getAutoBetEnabled, false));
    }

    public OwnerDeletionCheck checkOwner(Long userId) {
        long members = DataPermissionUtils.executeIgnore(() -> memberMapper.selectCount(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)));
        long unresolved = DataPermissionUtils.executeIgnore(() -> orderMapper.selectCount(
                new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, userId).eq(OrderDO::getStatus, "未开奖")));
        long pendingAmounts = DataPermissionUtils.executeIgnore(() -> amountRecordMapper.selectCount(
                new LambdaQueryWrapper<AmountRecordDO>().eq(AmountRecordDO::getUserId, userId)
                        .eq(AmountRecordDO::getStatus, "待审核")));
        long nonZeroBalances = DataPermissionUtils.executeIgnore(() -> memberMapper.selectCount(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId).ne(MemberDO::getBalance, ZERO)));
        long uncertainMarketOrders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectCount(
                new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, userId)
                        .in(OrderDO::getMarketStatus, UNCERTAIN_MARKET_STATUSES)));
        long openIssues = DataPermissionUtils.executeIgnore(() -> issueMapper.selectCount(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getStatus, "OPEN").isNotNull(IssueDO::getOpenedAt)));
        SystemStateDO state = DataPermissionUtils.executeIgnore(() -> systemStateMapper.selectOne(
                new LambdaQueryWrapper<SystemStateDO>().eq(SystemStateDO::getUserId, userId).last("LIMIT 1")));
        List<String> reasons = new ArrayList<>();
        if ((state != null && Boolean.TRUE.equals(state.getRoomOpen())) || openIssues > 0) reasons.add("房间仍在开放");
        if (members > 0) reasons.add("仍有 " + members + " 个会员，请先按安全流程处理会员");
        if (unresolved > 0) reasons.add("有 " + unresolved + " 笔订单尚未结算");
        if (uncertainMarketOrders > 0) reasons.add("有 " + uncertainMarketOrders + " 笔盘口订单状态未确认");
        if (pendingAmounts > 0) reasons.add("有 " + pendingAmounts + " 条上下分申请待审核");
        if (nonZeroBalances > 0) reasons.add("有 " + nonZeroBalances + " 个会员余额不为 0");
        return new OwnerDeletionCheck(members, reasons);
    }

    public TenantDeletionCheck checkTenant() {
        long members = DataPermissionUtils.executeIgnore(() -> memberMapper.selectCount(null));
        long orders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectCount(null));
        long pendingAmounts = DataPermissionUtils.executeIgnore(() -> amountRecordMapper.selectCount(
                new LambdaQueryWrapper<AmountRecordDO>().eq(AmountRecordDO::getStatus, "待审核")));
        List<String> reasons = new ArrayList<>();
        if (members > 0) reasons.add("仍有 " + members + " 个会员");
        if (orders > 0) reasons.add("仍有 " + orders + " 笔历史或当前订单");
        if (pendingAmounts > 0) reasons.add("仍有 " + pendingAmounts + " 条上下分申请待审核");
        return new TenantDeletionCheck(reasons);
    }

    private BigDecimal pendingRebateBet(Long userId, MemberDO member) {
        boolean hasRate = money(member.getNormalRate()).signum() != 0 || money(member.getLhhRate()).signum() != 0
                || money(member.getPartnerNormalRate()).signum() != 0 || money(member.getPartnerLhhRate()).signum() != 0;
        if (!hasRate || "BOT".equalsIgnoreCase(member.getMemberType()) || Boolean.TRUE.equals(member.getAutoProxy())) {
            return ZERO;
        }
        List<OrderDO> settled = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(
                new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, userId)
                        .eq(OrderDO::getMemberId, member.getId()).in(OrderDO::getStatus, "已中奖", "未中奖")
                        .ge(member.getFlowClearedAt() != null, OrderDO::getCreateTime, member.getFlowClearedAt())));
        BigDecimal settledBet = settled.stream().map(OrderDO::getAmount).map(this::money)
                .reduce(ZERO, BigDecimal::add);
        List<RebateRecordDO> records = DataPermissionUtils.executeIgnore(() -> rebateRecordMapper.selectList(
                new LambdaQueryWrapper<RebateRecordDO>().eq(RebateRecordDO::getUserId, userId)
                        .eq(RebateRecordDO::getMemberId, member.getId())
                        .ge(member.getFlowClearedAt() != null, RebateRecordDO::getCreateTime, member.getFlowClearedAt())));
        BigDecimal rebatedBet = records.stream().map(record -> money(record.getNormalBet()).add(money(record.getDragonBet())))
                .reduce(ZERO, BigDecimal::add);
        return money(settledBet.subtract(rebatedBet).max(ZERO));
    }

    private BigDecimal pendingPartnerRebateBet(Long userId, MemberDO puller) {
        if (!"拉手".equals(puller.getTag())) return ZERO;
        List<MemberDO> linkedMembers = DataPermissionUtils.executeIgnore(() -> memberMapper.selectList(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                        .eq(MemberDO::getPartner, puller.getName()).ne(MemberDO::getId, puller.getId())));
        return linkedMembers.stream()
                .filter(member -> money(member.getPartnerNormalRate()).signum() != 0
                        || money(member.getPartnerLhhRate()).signum() != 0)
                .map(member -> pendingRebateBet(userId, member))
                .reduce(ZERO, BigDecimal::add);
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    public record DeletionCheck(MemberDO member, List<String> reasons, boolean roomOpen, long unsettledOrders,
                                long uncertainMarketOrders, long pendingAmounts, long runningTasks,
                                BigDecimal balance, BigDecimal pendingRebateBet) {
        static DeletionCheck missing() {
            return new DeletionCheck(null, List.of("会员不存在"), false, 0, 0, 0, 0, ZERO, ZERO);
        }
        public boolean allowed() { return member != null && reasons.isEmpty(); }
        public List<String> flowClearReasons() {
            List<String> result = new ArrayList<>();
            if (roomOpen) result.add("当前正在开盘，请先关闭房间");
            if (unsettledOrders > 0) result.add("有 " + unsettledOrders + " 笔订单尚未结算");
            if (uncertainMarketOrders > 0) result.add("有 " + uncertainMarketOrders + " 笔盘口订单仍在确认或退码处理中");
            if (runningTasks > 0) result.add("自动托任务正在执行，请稍后重试");
            return result;
        }
        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("allowed", allowed());
            result.put("reasons", reasons);
            result.put("roomOpen", roomOpen);
            result.put("unsettledOrders", unsettledOrders);
            result.put("uncertainMarketOrders", uncertainMarketOrders);
            result.put("pendingAmounts", pendingAmounts);
            result.put("runningTasks", runningTasks);
            result.put("balance", balance);
            result.put("pendingRebateBet", pendingRebateBet);
            return result;
        }
    }

    public record OwnerDeletionCheck(long members, List<String> reasons) {
        public boolean allowed() { return reasons.isEmpty(); }
    }

    public record TenantDeletionCheck(List<String> reasons) {
        public boolean allowed() { return reasons.isEmpty(); }
    }
}
