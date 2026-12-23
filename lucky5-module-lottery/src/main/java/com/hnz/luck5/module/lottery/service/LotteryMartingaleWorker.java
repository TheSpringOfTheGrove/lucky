package com.hnz.luck5.module.lottery.service;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.module.lottery.dal.dataobject.IssueDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MartingaleExecutionDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MartingalePlanDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.mysql.IssueMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MartingaleExecutionMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MartingalePlanMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LotteryMartingaleWorker {

    private final MartingaleExecutionMapper executionMapper;
    private final MartingalePlanMapper planMapper;
    private final IssueMapper issueMapper;
    private final MemberMapper memberMapper;
    private final LotteryMartingaleService martingaleService;
    private final LotteryService lotteryService;

    @Transactional(rollbackFor = Exception.class)
    public void execute(String executionId, Long userId) {
        MartingaleExecutionDO execution = DataPermissionUtils.executeIgnore(() -> executionMapper.selectOne(
                new LambdaQueryWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getId, executionId)
                        .eq(MartingaleExecutionDO::getUserId, userId).last("LIMIT 1 FOR UPDATE")));
        if (execution == null || !"SCHEDULED".equals(execution.getStatus())) return;
        MartingalePlanDO plan = martingaleService.requirePlanForWorker(execution.getPlanId(), userId);
        if (plan == null || !LotteryMartingaleService.STATUS_RUNNING.equals(plan.getStatus())) {
            complete(execution, "CANCELED", null, "计划未运行");
            return;
        }
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getPeriod, execution.getPeriod()).last("LIMIT 1 FOR UPDATE")));
        if (issue == null || !"OPEN".equals(issue.getStatus()) || issue.getOpenedAt() == null) {
            complete(execution, "SKIPPED", null, "本期未正式开放");
            return;
        }
        MemberDO member = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getId, execution.getMemberId())
                        .eq(MemberDO::getUserId, userId).last("LIMIT 1 FOR UPDATE")));
        if (member == null || Boolean.TRUE.equals(member.getAutoProxy()) || "BOT".equals(member.getMemberType())) {
            complete(execution, "FAILED", null, "玩家已不可用");
            martingaleService.markReview(plan, "玩家已不可用");
            return;
        }
        if (Boolean.TRUE.equals(execution.getSimulation())) {
            execution.setStatus("WAITING");
            execution.setError("");
            executionMapper.updateById(execution);
            return;
        }
        Map<String, Object> result = lotteryService.placeMartingaleBet(userId, member.getId(), execution.getPeriod(),
                execution.getContent(), plan.getChannel(), plan.getId(), execution.getId(), plan.getSelectionHash());
        execution.setStatus("WAITING");
        execution.setOrderId((String) result.get("orderId"));
        execution.setError("");
        executionMapper.updateById(execution);
    }

    /** Placement rolled back, so record a durable review state in a new transaction. */
    @Transactional(rollbackFor = Exception.class)
    public void fail(String executionId, Long userId, RuntimeException cause) {
        MartingaleExecutionDO execution = DataPermissionUtils.executeIgnore(() -> executionMapper.selectOne(
                new LambdaQueryWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getId, executionId)
                        .eq(MartingaleExecutionDO::getUserId, userId).last("LIMIT 1 FOR UPDATE")));
        if (execution == null || !"SCHEDULED".equals(execution.getStatus())) return;
        String reason = cause instanceof ServiceException serviceException
                ? StrUtil.blankToDefault(serviceException.getMessage(), "本期下注未完成") : "本期下注未完成";
        complete(execution, "FAILED", null, reason);
        MartingalePlanDO plan = DataPermissionUtils.executeIgnore(() -> planMapper.selectOne(
                new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getId, execution.getPlanId())
                        .eq(MartingalePlanDO::getUserId, userId).last("LIMIT 1 FOR UPDATE")));
        if (plan != null) martingaleService.markReview(plan, reason);
    }

    private void complete(MartingaleExecutionDO execution, String status, String orderId, String error) {
        execution.setStatus(status);
        execution.setOrderId(orderId);
        execution.setError(StrUtil.sub(error, 0, 1000));
        execution.setCompletedAt(LocalDateTime.now());
        executionMapper.updateById(execution);
    }
}
