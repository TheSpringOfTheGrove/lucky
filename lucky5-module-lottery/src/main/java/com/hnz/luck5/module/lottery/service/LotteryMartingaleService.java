package com.hnz.luck5.module.lottery.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.module.lottery.controller.app.vo.LotteryRoomReqVO;
import com.hnz.luck5.module.lottery.dal.dataobject.IssueDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MartingaleExecutionDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MartingalePlanDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OddDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.mysql.IssueMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MartingaleExecutionMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MartingalePlanMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_CONTENT_INVALID;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.ROOM_CREDENTIAL_INVALID;

/** Durable player martingale plans. Scheduling is issue-driven; no browser timer participates in execution. */
@Service
@RequiredArgsConstructor
public class LotteryMartingaleService {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_PAUSED = "PAUSED";
    public static final String STATUS_REVIEW = "REVIEW";
    public static final String STATUS_STOPPING = "STOPPING";
    public static final String STATUS_STOPPED = "STOPPED";
    public static final String STATUS_FINISHED = "FINISHED";
    private static final String WEB_GROUP = "网页群";
    private static final String WEB_PRIVATE = "网页私聊";
    private static final int MAX_PLANS_PER_MEMBER = 10;
    private static final int AMOUNT_LEVELS = 10;
    private static final Pattern TERMINAL_AMOUNT = Pattern.compile(
            "(?s)^(.*?)(各|=|倒[一二三四]定/|[二三四]定倒/)(\\d+(?:\\.\\d+)?|\\.\\d+)\\s*$");

    private final MartingalePlanMapper planMapper;
    private final MartingaleExecutionMapper executionMapper;
    private final IssueMapper issueMapper;
    private final OrderMapper orderMapper;
    private final LotteryBettingService bettingService;

    public Map<String, Object> preview(MemberDO member, String content, List<OddDO> odds) {
        Preview preview = buildPreview(content, odds);
        return map("content", content.trim(), "count", preview.items().size(),
                "baseAmount", preview.baseAmount(), "totalAmount", money(preview.baseAmount()
                        .multiply(BigDecimal.valueOf(preview.items().size()))),
                "selectionHash", preview.selectionHash(),
                "selections", preview.items().stream().limit(500)
                        .map(LotteryBettingService.ParsedBet::selection).toList(),
                "selectionsTruncated", preview.items().size() > 500,
                "amounts", generatedAmounts(preview.baseAmount(), 2, List.of()));
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> save(MemberDO member, String channel, LotteryRoomReqVO.MartingaleSave request,
                                    List<OddDO> odds) {
        requireRoomChannel(channel);
        Preview preview = buildPreview(request.getContent(), odds);
        MartingalePlanDO plan = StrUtil.isBlank(request.getId()) ? null : requirePlan(request.getId(), member, true);
        if (plan == null) {
            Long count = DataPermissionUtils.executeIgnore(() -> planMapper.selectCount(
                    new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getUserId, member.getUserId())
                            .eq(MartingalePlanDO::getMemberId, member.getId())));
            if (count >= MAX_PLANS_PER_MEMBER) throw exception(BET_CONTENT_INVALID);
            plan = new MartingalePlanDO();
            plan.setId(IdUtil.fastSimpleUUID());
            plan.setUserId(member.getUserId());
            plan.setMemberId(member.getId());
            plan.setChannel(channel);
            plan.setStatus(STATUS_DRAFT);
            plan.setCurrentStep(0);
            plan.setCycleExecuted(0);
            plan.setTotalExecuted(0);
            plan.setSimulationCompleted(0);
            plan.setVersion(0);
        } else if (!Set.of(STATUS_DRAFT, STATUS_STOPPED, STATUS_FINISHED, STATUS_REVIEW).contains(plan.getStatus())) {
            throw exception(BET_CONTENT_INVALID);
        }
        plan.setContent(request.getContent().trim());
        plan.setSelectionHash(preview.selectionHash());
        plan.setSelectionSnapshot(snapshot(preview.items()));
        plan.setBaseAmount(preview.baseAmount());
        plan.setItemCount(preview.items().size());
        plan.setWinPolicy(request.getWinPolicy());
        plan.setMultiplier(request.getMultiplier());
        plan.setMaxExecutions(request.getMaxExecutions());
        plan.setEndPolicy(request.getEndPolicy());
        plan.setSimulationEnabled(Boolean.TRUE.equals(request.getSimulationEnabled()));
        plan.setSimulationCount(Boolean.TRUE.equals(request.getSimulationEnabled()) ? request.getSimulationCount() : 0);
        plan.setAmountsJson(JSONUtil.toJsonStr(generatedAmounts(preview.baseAmount(), request.getMultiplier(),
                request.getAmounts() == null ? List.of() : request.getAmounts())));
        plan.setReason("");
        if (plan.getCreateTime() == null) planMapper.insert(plan); else planMapper.updateById(plan);
        return planView(plan);
    }

    public List<Map<String, Object>> list(MemberDO member) {
        List<MartingalePlanDO> plans = DataPermissionUtils.executeIgnore(() -> planMapper.selectList(
                new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getUserId, member.getUserId())
                        .eq(MartingalePlanDO::getMemberId, member.getId())
                        .orderByDesc(MartingalePlanDO::getCreateTime).orderByDesc(MartingalePlanDO::getId)));
        return plans.stream().map(this::planView).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> control(MemberDO member, String planId, String action) {
        MartingalePlanDO plan = requirePlan(planId, member, true);
        LocalDateTime now = LocalDateTime.now();
        switch (action) {
            case "START" -> {
                if (!Set.of(STATUS_DRAFT, STATUS_STOPPED, STATUS_FINISHED, STATUS_REVIEW).contains(plan.getStatus())) {
                    throw exception(BET_CONTENT_INVALID);
                }
                resetRun(plan, now);
                planMapper.updateById(plan);
                scheduleCurrent(plan);
            }
            case "PAUSE" -> {
                if (!STATUS_RUNNING.equals(plan.getStatus())) throw exception(BET_CONTENT_INVALID);
                plan.setStatus(STATUS_PAUSED);
                plan.setReason("已暂停");
                planMapper.updateById(plan);
                cancelScheduled(plan, "计划已暂停");
            }
            case "RESUME" -> {
                if (!Set.of(STATUS_PAUSED, STATUS_REVIEW).contains(plan.getStatus())) throw exception(BET_CONTENT_INVALID);
                plan.setStatus(STATUS_RUNNING);
                plan.setReason("");
                planMapper.updateById(plan);
                scheduleCurrent(plan);
            }
            case "STOP" -> {
                if (Set.of(STATUS_STOPPED, STATUS_FINISHED).contains(plan.getStatus())) return planView(plan);
                cancelScheduled(plan, "计划已停止");
                boolean waiting = DataPermissionUtils.executeIgnore(() -> executionMapper.selectCount(
                        new LambdaQueryWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, plan.getUserId())
                                .eq(MartingaleExecutionDO::getPlanId, plan.getId())
                                .eq(MartingaleExecutionDO::getStatus, "WAITING"))) > 0;
                plan.setStatus(waiting ? STATUS_STOPPING : STATUS_STOPPED);
                plan.setReason(waiting ? "等待本期结算后停止" : "已停止");
                if (!waiting) plan.setStoppedAt(now);
                planMapper.updateById(plan);
            }
            default -> throw exception(BET_CONTENT_INVALID);
        }
        return planView(requirePlan(planId, member, false));
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(MemberDO member, String planId) {
        MartingalePlanDO plan = requirePlan(planId, member, true);
        if (Set.of(STATUS_RUNNING, STATUS_PAUSED, STATUS_STOPPING).contains(plan.getStatus())) {
            throw exception(BET_CONTENT_INVALID);
        }
        planMapper.deleteById(plan);
    }

    public void schedule(Long userId, String period) {
        List<MartingalePlanDO> plans = DataPermissionUtils.executeIgnore(() -> planMapper.selectList(
                new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getUserId, userId)
                        .eq(MartingalePlanDO::getStatus, STATUS_RUNNING).orderByAsc(MartingalePlanDO::getId)));
        for (MartingalePlanDO plan : plans) scheduleOne(plan, period);
    }

    @Transactional(rollbackFor = Exception.class)
    public void handleSettlement(Long userId, String period) {
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getPeriod, period).last("LIMIT 1")));
        if (issue == null || StrUtil.isBlank(issue.getResult())) return;
        List<MartingaleExecutionDO> executions = DataPermissionUtils.executeIgnore(() -> executionMapper.selectList(
                new LambdaQueryWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, userId)
                        .eq(MartingaleExecutionDO::getPeriod, period)
                        .eq(MartingaleExecutionDO::getStatus, "WAITING")
                        .orderByAsc(MartingaleExecutionDO::getCreateTime)));
        for (MartingaleExecutionDO execution : executions) settleExecution(execution, issue.getResult());
    }

    public String rewriteContent(String content, BigDecimal amount) {
        List<String> commands = bettingService.splitCommandsForDisplay(content);
        List<String> rewritten = new ArrayList<>(commands.size());
        for (String command : commands) {
            Matcher matcher = TERMINAL_AMOUNT.matcher(command.trim());
            if (!matcher.matches()) throw exception(BET_CONTENT_INVALID);
            rewritten.add(matcher.group(1) + matcher.group(2) + plainAmount(amount));
        }
        return String.join("\n", rewritten);
    }

    public String selectionHash(List<LotteryBettingService.ParsedBet> items) {
        StringBuilder value = new StringBuilder();
        for (LotteryBettingService.ParsedBet item : items) {
            value.append(item.play()).append('\u001f').append(item.selection()).append('\u001e');
        }
        return DigestUtil.sha256Hex(value.toString());
    }

    public BigDecimal amountFor(MartingalePlanDO plan, int step) {
        JSONArray array = JSONUtil.parseArray(plan.getAmountsJson());
        if (step < array.size()) return money(array.getBigDecimal(step));
        BigDecimal last = money(array.getBigDecimal(array.size() - 1));
        return money(last.multiply(BigDecimal.valueOf(plan.getMultiplier()).pow(step - array.size() + 1)));
    }

    public MartingalePlanDO requirePlanForWorker(String id, Long userId) {
        return DataPermissionUtils.executeIgnore(() -> planMapper.selectOne(
                new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getId, id)
                        .eq(MartingalePlanDO::getUserId, userId).last("LIMIT 1 FOR UPDATE")));
    }

    public void markReview(MartingalePlanDO plan, String reason) {
        plan.setStatus(STATUS_REVIEW);
        plan.setReason(StrUtil.sub(reason, 0, 1000));
        planMapper.updateById(plan);
    }

    /** Stop future martingale activity before a member is removed, while retaining execution history for audit. */
    public void stopForMember(Long userId, String memberId, String reason) {
        LocalDateTime now = LocalDateTime.now();
        DataPermissionUtils.executeIgnore(() -> executionMapper.update(null,
                new LambdaUpdateWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, userId)
                        .eq(MartingaleExecutionDO::getMemberId, memberId)
                        .eq(MartingaleExecutionDO::getStatus, "SCHEDULED")
                        .set(MartingaleExecutionDO::getStatus, "CANCELED")
                        .set(MartingaleExecutionDO::getError, reason)
                        .set(MartingaleExecutionDO::getCompletedAt, now)));
        DataPermissionUtils.executeIgnore(() -> executionMapper.update(null,
                new LambdaUpdateWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, userId)
                        .eq(MartingaleExecutionDO::getMemberId, memberId)
                        .eq(MartingaleExecutionDO::getStatus, "WAITING")
                        .eq(MartingaleExecutionDO::getSimulation, true)
                        .set(MartingaleExecutionDO::getStatus, "CANCELED")
                        .set(MartingaleExecutionDO::getError, reason)
                        .set(MartingaleExecutionDO::getCompletedAt, now)));
        DataPermissionUtils.executeIgnore(() -> planMapper.update(null,
                new LambdaUpdateWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getUserId, userId)
                        .eq(MartingalePlanDO::getMemberId, memberId)
                        .in(MartingalePlanDO::getStatus, STATUS_DRAFT, STATUS_RUNNING, STATUS_PAUSED,
                                STATUS_REVIEW, STATUS_STOPPING)
                        .set(MartingalePlanDO::getStatus, STATUS_STOPPED)
                        .set(MartingalePlanDO::getReason, reason)
                        .set(MartingalePlanDO::getStoppedAt, now)));
    }

    private Preview buildPreview(String content, List<OddDO> odds) {
        List<LotteryBettingService.ParsedBet> items = bettingService.parsePreview(content, odds);
        if (items.isEmpty() || items.stream().anyMatch(item -> "龙虎".equals(item.play()))) {
            throw exception(BET_CONTENT_INVALID);
        }
        BigDecimal base = money(items.get(0).amount());
        if (base.signum() <= 0 || items.stream().anyMatch(item -> money(item.amount()).compareTo(base) != 0)) {
            throw exception(BET_CONTENT_INVALID);
        }
        return new Preview(items, base, selectionHash(items));
    }

    private void resetRun(MartingalePlanDO plan, LocalDateTime now) {
        plan.setStatus(STATUS_RUNNING);
        plan.setReason("");
        plan.setCurrentStep(0);
        plan.setCycleExecuted(0);
        plan.setTotalExecuted(0);
        plan.setSimulationCompleted(0);
        plan.setStartedAt(now);
        plan.setStoppedAt(null);
    }

    private void scheduleCurrent(MartingalePlanDO plan) {
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, plan.getUserId())
                        .eq(IssueDO::getStatus, "OPEN").isNotNull(IssueDO::getOpenedAt)
                        .orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
        if (issue != null) scheduleOne(plan, issue.getPeriod());
    }

    private void scheduleOne(MartingalePlanDO plan, String period) {
        if (!STATUS_RUNNING.equals(plan.getStatus()) || StrUtil.isBlank(period)) return;
        Long outstanding = DataPermissionUtils.executeIgnore(() -> executionMapper.selectCount(
                new LambdaQueryWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, plan.getUserId())
                        .eq(MartingaleExecutionDO::getPlanId, plan.getId())
                        .in(MartingaleExecutionDO::getStatus, "SCHEDULED", "WAITING")));
        if (outstanding > 0) return;
        boolean simulation = Boolean.TRUE.equals(plan.getSimulationEnabled())
                && plan.getSimulationCompleted() < plan.getSimulationCount();
        int step = Math.max(plan.getCurrentStep(), 0);
        BigDecimal amount = amountFor(plan, step);
        MartingaleExecutionDO execution = new MartingaleExecutionDO();
        execution.setId(IdUtil.fastSimpleUUID());
        execution.setUserId(plan.getUserId());
        execution.setPlanId(plan.getId());
        execution.setMemberId(plan.getMemberId());
        execution.setPeriod(period);
        execution.setSimulation(simulation);
        execution.setStepNo(step);
        execution.setPerBetAmount(amount);
        execution.setTotalAmount(money(amount.multiply(BigDecimal.valueOf(plan.getItemCount()))));
        execution.setContent(rewriteContent(plan.getContent(), amount));
        execution.setStatus("SCHEDULED");
        execution.setOrderId("");
        execution.setOutcome("PENDING");
        execution.setError("");
        execution.setNextAttemptAt(LocalDateTime.now());
        try {
            executionMapper.insert(execution);
        } catch (DuplicateKeyException ignored) {
            // OPEN replay and restart reconciliation converge on the same per-plan/per-period row.
        }
    }

    private void settleExecution(MartingaleExecutionDO execution, String result) {
        MartingalePlanDO plan = DataPermissionUtils.executeIgnore(() -> planMapper.selectOne(
                new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getId, execution.getPlanId())
                        .eq(MartingalePlanDO::getUserId, execution.getUserId()).last("LIMIT 1 FOR UPDATE")));
        if (plan == null) return;
        boolean won;
        if (Boolean.TRUE.equals(execution.getSimulation())) {
            LotteryBettingService.DrawResult draw = bettingService.deriveDraw(result);
            won = snapshotBets(plan.getSelectionSnapshot()).stream().anyMatch(item -> bettingService.isWinning(item, draw));
            plan.setSimulationCompleted(plan.getSimulationCompleted() + 1);
        } else {
            OrderDO order = DataPermissionUtils.executeIgnore(() -> orderMapper.selectOne(
                    new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getId, execution.getOrderId())
                            .eq(OrderDO::getUserId, execution.getUserId()).last("LIMIT 1")));
            if (order == null || "未开奖".equals(order.getStatus())) return;
            won = "已中奖".equals(order.getStatus()) || money(order.getWin()).signum() > 0;
        }
        execution.setStatus("COMPLETED");
        execution.setOutcome(won ? "WIN" : "LOSE");
        execution.setCompletedAt(LocalDateTime.now());
        executionMapper.updateById(execution);

        plan.setTotalExecuted(plan.getTotalExecuted() + 1);
        plan.setCycleExecuted(plan.getCycleExecuted() + 1);
        if (STATUS_STOPPING.equals(plan.getStatus())) {
            stop(plan, "已停止");
        } else if (won && "STOP".equals(plan.getWinPolicy())) {
            plan.setStatus(STATUS_FINISHED);
            plan.setReason("中奖后停止");
            plan.setStoppedAt(LocalDateTime.now());
        } else if (won && "RESET".equals(plan.getWinPolicy())) {
            plan.setCurrentStep(0);
            plan.setCycleExecuted(0);
        } else {
            plan.setCurrentStep(plan.getCurrentStep() + 1);
        }
        if (Set.of(STATUS_RUNNING, STATUS_PAUSED).contains(plan.getStatus())
                && plan.getMaxExecutions() > 0 && plan.getCycleExecuted() >= plan.getMaxExecutions()) {
            if ("RESET".equals(plan.getEndPolicy())) {
                plan.setCurrentStep(0);
                plan.setCycleExecuted(0);
            } else {
                stop(plan, "达到执行次数");
            }
        }
        planMapper.updateById(plan);
    }

    private void stop(MartingalePlanDO plan, String reason) {
        plan.setStatus(STATUS_STOPPED);
        plan.setReason(reason);
        plan.setStoppedAt(LocalDateTime.now());
    }

    private void cancelScheduled(MartingalePlanDO plan, String reason) {
        DataPermissionUtils.executeIgnore(() -> executionMapper.update(null,
                new LambdaUpdateWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, plan.getUserId())
                        .eq(MartingaleExecutionDO::getPlanId, plan.getId())
                        .eq(MartingaleExecutionDO::getStatus, "SCHEDULED")
                        .set(MartingaleExecutionDO::getStatus, "CANCELED")
                        .set(MartingaleExecutionDO::getError, reason)
                        .set(MartingaleExecutionDO::getCompletedAt, LocalDateTime.now())));
    }

    private MartingalePlanDO requirePlan(String id, MemberDO member, boolean lock) {
        MartingalePlanDO plan = DataPermissionUtils.executeIgnore(() -> planMapper.selectOne(
                new LambdaQueryWrapper<MartingalePlanDO>().eq(MartingalePlanDO::getId, id)
                        .eq(MartingalePlanDO::getUserId, member.getUserId())
                        .eq(MartingalePlanDO::getMemberId, member.getId())
                        .last(lock ? "LIMIT 1 FOR UPDATE" : "LIMIT 1")));
        if (plan == null) throw exception(BET_CONTENT_INVALID);
        return plan;
    }

    private void requireRoomChannel(String channel) {
        if (!Set.of(WEB_GROUP, WEB_PRIVATE).contains(channel)) throw exception(ROOM_CREDENTIAL_INVALID);
    }

    private List<BigDecimal> generatedAmounts(BigDecimal base, int multiplier, List<BigDecimal> custom) {
        List<BigDecimal> result = new ArrayList<>(AMOUNT_LEVELS);
        for (int index = 0; index < AMOUNT_LEVELS; index++) {
            if (index < custom.size()) result.add(money(custom.get(index)));
            else if (index == 0) result.add(base);
            else result.add(money(result.get(index - 1).multiply(BigDecimal.valueOf(multiplier))));
        }
        if (result.stream().anyMatch(value -> value == null || value.signum() <= 0)) throw exception(BET_CONTENT_INVALID);
        return result;
    }

    private String snapshot(List<LotteryBettingService.ParsedBet> items) {
        return JSONUtil.toJsonStr(items.stream().map(item -> map("play", item.play(), "selection", item.selection())).toList());
    }

    private List<LotteryBettingService.ParsedBet> snapshotBets(String snapshot) {
        JSONArray values = JSONUtil.parseArray(snapshot);
        List<LotteryBettingService.ParsedBet> result = new ArrayList<>(values.size());
        for (Object value : values) {
            JSONObject item = JSONUtil.parseObj(value);
            result.add(new LotteryBettingService.ParsedBet(item.getStr("play"), item.getStr("selection"),
                    BigDecimal.ONE, BigDecimal.ONE));
        }
        return result;
    }

    private Map<String, Object> planView(MartingalePlanDO plan) {
        List<MartingaleExecutionDO> executions = DataPermissionUtils.executeIgnore(() -> executionMapper.selectList(
                new LambdaQueryWrapper<MartingaleExecutionDO>().eq(MartingaleExecutionDO::getUserId, plan.getUserId())
                        .eq(MartingaleExecutionDO::getPlanId, plan.getId())
                        .orderByDesc(MartingaleExecutionDO::getCreateTime).last("LIMIT 50")));
        return map("id", plan.getId(), "content", plan.getContent(), "baseAmount", plan.getBaseAmount(),
                "itemCount", plan.getItemCount(), "winPolicy", plan.getWinPolicy(),
                "multiplier", plan.getMultiplier(), "maxExecutions", plan.getMaxExecutions(),
                "endPolicy", plan.getEndPolicy(), "simulationEnabled", plan.getSimulationEnabled(),
                "simulationCount", plan.getSimulationCount(), "simulationCompleted", plan.getSimulationCompleted(),
                "amounts", JSONUtil.parseArray(plan.getAmountsJson()).toList(BigDecimal.class),
                "status", plan.getStatus(), "currentStep", plan.getCurrentStep(),
                "cycleExecuted", plan.getCycleExecuted(), "totalExecuted", plan.getTotalExecuted(),
                "reason", plan.getReason(), "createdAt", plan.getCreateTime(),
                "executions", executions.stream().map(item -> map("id", item.getId(), "period", item.getPeriod(),
                        "simulation", item.getSimulation(), "stepNo", item.getStepNo(),
                        "perBetAmount", item.getPerBetAmount(), "totalAmount", item.getTotalAmount(),
                        "status", item.getStatus(), "outcome", item.getOutcome(), "orderId", item.getOrderId(),
                        "error", item.getError(), "createdAt", item.getCreateTime())).toList());
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2) : value.setScale(2, RoundingMode.HALF_UP);
    }

    private String plainAmount(BigDecimal value) {
        return money(value).stripTrailingZeros().toPlainString();
    }

    private Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) result.put(String.valueOf(values[index]), values[index + 1]);
        return result;
    }

    private record Preview(List<LotteryBettingService.ParsedBet> items, BigDecimal baseAmount,
                           String selectionHash) {
    }
}
