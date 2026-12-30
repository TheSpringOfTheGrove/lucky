package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.AmountRecordDO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_LIMIT_INVALID;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.PLAY_TYPE_DISABLED;

/**
 * Centralized text templates for member-facing robot replies.
 *
 * <p>The wording intentionally follows the established Lucky5 room protocol. Keep business values as parameters so
 * every message channel renders the same receipt instead of rebuilding similar strings independently.</p>
 */
@Component
public class LotteryRobotReplyTemplate {

    private static final String INVALID_COMMAND_FORMAT = "交房源样式错误";
    private static final String PLAY_NOT_ENABLED = "当前玩法未开启";
    private static final Pattern ACCEPTED_RECEIPT_COMMANDS = Pattern.compile(
            "(?ms)(^\\[挂牌时间\\][^\\r\\n]*\\R)(.*?)(?=\\R【户型审核成功】)");
    private static final Pattern REJECTED_COMMAND_BLOCK = Pattern.compile(
            "(?m)^\\[[^\\r\\n]*\\]\\R(?:" + INVALID_COMMAND_FORMAT + "|" + PLAY_NOT_ENABLED
                    + "|" + Pattern.quote(BET_LIMIT_INVALID.getMsg()) + ")\\R");

    private final LotteryBettingService bettingService = new LotteryBettingService();

    public record CurrentOrder(String period, String content, boolean confirmed) {
    }

    public String roomClosed(String memberName) {
        return "@" + memberName + "\n" + roomClosedReason();
    }

    public String roomClosedReason() {
        return "机器人尚未启动，请联系老师";
    }

    public String periodClosed(String memberName) {
        return "@" + memberName + "\n已结束";
    }

    public String drawResult(String period, String numbers) {
        LotteryBettingService.DrawResult draw = bettingService.deriveDraw(numbers);
        return "^^--| " + periodSuffix(period) + "期开奖结果-"
                + String.join("|", draw.digits().stream().map(String::valueOf).toList())
                + "|" + draw.dragonTiger();
    }

    public String dailyClosingGreeting() {
        return "祝各位老板生活愉快 好梦哦💤";
    }

    public String balance(String memberName, List<CurrentOrder> currentOrders, BigDecimal balance) {
        String orders = currentOrders.isEmpty() ? "目前无房源" : balanceOrders(currentOrders);
        return "@" + memberName + "\n【目前房源】：\n" + orders
                + (currentOrders.isEmpty() ? "\n" : "\n\n")
                + "【您目前】：\n" + number(balance);
    }

    private String balanceOrders(List<CurrentOrder> currentOrders) {
        List<String> periods = new ArrayList<>();
        String currentPeriod = null;
        for (CurrentOrder order : currentOrders) {
            if (!java.util.Objects.equals(currentPeriod, order.period())) {
                currentPeriod = order.period();
                periods.add("[挂牌时间]" + periodSuffix(order.period()));
            }
            // Replace the immutable string stored in the list after appending each command. This avoids exposing
            // parser details to the room service while keeping one period header and one status per command.
            int periodIndex = periods.size() - 1;
            String status = order.confirmed() ? "房源已录入成功✓✓" : "正在确认明细";
            String commandRows = bettingService.splitCommandsForDisplay(order.content()).stream()
                    .map(command -> command + "\n【状态】:" + status)
                    .reduce((left, right) -> left + "\n\n" + right)
                    .orElse("");
            String periodRows = periods.get(periodIndex);
            periods.set(periodIndex, periodRows + (periodRows.contains("\n") ? "\n\n" : "\n") + commandRows);
        }
        return String.join("\n\n", periods);
    }

    public String profitLoss(String memberName, BigDecimal profitLoss) {
        return "@" + memberName + "\nyk：" + number(profitLoss);
    }

    public String flow(String memberName, BigDecimal total, BigDecimal normal, BigDecimal dragon) {
        return "@" + memberName + "\n累计流水：" + fixed(total, 2)
                + "，普通：" + fixed(normal, 2) + "，龙虎：" + fixed(dragon, 2);
    }

    public String flowRebate(String memberName, BigDecimal pendingNormal, BigDecimal pendingDragon,
                             BigDecimal paidNormal, BigDecimal paidDragon, BigDecimal balance) {
        return "@" + memberName + "\n可返流水：" + fixed(pendingNormal.add(pendingDragon), 2)
                + "，普通：" + fixed(pendingNormal, 2) + "，龙虎：" + fixed(pendingDragon, 2)
                + "\n返还水：" + fixed(paidNormal.add(paidDragon), 3)
                + "，普通：" + fixed(paidNormal, 3) + "，龙虎：" + fixed(paidDragon, 3)
                + "\n目前：" + fixed(balance, 2);
    }

    public String flowUnavailable(String memberName) {
        return "@" + memberName + "\n当前不可查流水";
    }

    public String amountHistory(String memberName, List<AmountRecordDO> records) {
        if (records == null || records.isEmpty()) {
            return "@" + memberName + "\n暂无上下分记录";
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM-dd HH:mm");
        String details = records.stream().map(record ->
                (record.getCreateTime() == null ? "" : record.getCreateTime().format(formatter) + " ")
                        + record.getType() + "：" + number(record.getAmount())
                        + "（" + record.getStatus() + "）").reduce((left, right) -> left + "\n" + right).orElse("");
        return "@" + memberName + "\n最近上下分：\n" + details;
    }

    private String fixed(BigDecimal value, int scale) {
        return (value == null ? BigDecimal.ZERO : value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    public String followResult(String memberName, String result) {
        return "@" + memberName + "\n" + result;
    }

    public String followBalanceStopped(String memberName) {
        return "@" + memberName + "\n余额不足，跟单已停止";
    }

    public String followSourceFailed(String memberName) {
        return "@" + memberName + "\n原下注未成功，这条跟单已停止";
    }

    public String noDrawResult(String memberName) {
        return "@" + memberName + "\n暂无开奖结果";
    }

    public String cancelCurrentNoRecord(String memberName) {
        return "@" + memberName + "\n当前期没有可取消的订单";
    }

    public String cancelCurrentResult(String memberName, int cancelled, int pending, int rejected) {
        if (cancelled == 0 && pending == 0) {
            return "@" + memberName + "\n当前期订单不能退码";
        }
        return "@" + memberName + "\n" + cancelCurrentSummary(cancelled, pending, rejected);
    }

    public String followStopResult(String memberName, int stopped, int matched,
                                   int cancelled, int pending, int rejected) {
        String stoppedText = stopped > 0 ? "所有跟单已停止" : "当前没有进行中的跟单";
        String cancellationText = matched == 0 ? "当前期没有可退的跟单订单"
                : cancelled == 0 && pending == 0 ? "当前期跟单订单不能退码"
                : cancelCurrentSummary(cancelled, pending, rejected);
        return "@" + memberName + "\n" + stoppedText + "\n" + cancellationText;
    }

    private String cancelCurrentSummary(int cancelled, int pending, int rejected) {
        List<String> results = new java.util.ArrayList<>();
        if (cancelled > 0) results.add("已退码" + cancelled + "笔");
        if (pending > 0) results.add("退码处理中" + pending + "笔");
        if (rejected > 0) results.add("未能退码" + rejected + "笔");
        return "当前期" + String.join("，", results);
    }

    public String periodSummary(List<String> memberCommands) {
        if (memberCommands == null || memberCommands.isEmpty()) {
            return "";
        }
        return "本期成功订单\n" + String.join("\n", memberCommands) + "\n------------";
    }

    public String amountPending(String memberName) {
        return "@" + memberName + "\n请稍后";
    }

    public String amountAudited(String memberName, String type, BigDecimal amount, String status,
                                BigDecimal balance) {
        String amountText = number(amount);
        if ("已通过".equals(status)) {
            return "上分".equals(type)
                    ? "@" + memberName + "\n审批通过[加油" + amountText + "]\n现在:" + number(balance)
                    : "@" + memberName + "\n考核成功下" + amountText + "\n现在:" + number(balance);
        }
        return "@" + memberName + "\n" + type + "审核不通过["
                + ("上分".equals(type) ? "上" : "下") + amountText + "]";
    }

    public String cancelSucceeded(String originalReceipt) {
        if (originalReceipt == null || originalReceipt.isBlank()) {
            return "已退码";
        }
        String receipt = originalReceipt.stripTrailing();
        if (receipt.endsWith("tui碼成功") || receipt.endsWith("退码成功")) return receipt;
        while (!receipt.isEmpty()) {
            int lastLineStart = receipt.lastIndexOf('\n') + 1;
            String lastLine = receipt.substring(lastLineStart).trim();
            if (!List.of("点击退码", "已退码", "正在确认明细").contains(lastLine)) {
                break;
            }
            receipt = receipt.substring(0, Math.max(0, lastLineStart - 1)).stripTrailing();
        }
        return receipt.isEmpty() ? "已退码" : receipt + "\n\n已退码";
    }

    public String cancelSuccessReceipt(String memberName, String period, int sequence, String content,
                                       int itemCount, BigDecimal refunded, BigDecimal balance) {
        return "@" + memberName + "\n[挂牌时间]" + period
                + "\n【编号】： " + sequence + "\n" + bettingService.completeCommandsForReceipt(content)
                + "\n【套内】：" + itemCount
                + "\n【退面积】：" + receiptMoney(refunded)
                + "\n【面积】：" + receiptMoney(balance)
                + "\ntui碼成功";
    }

    public String cancelPending(String orderId) {
        return "";
    }

    public String cancelRejected(String memberName) {
        return "@" + memberName + "\n退码失败，当前订单不能退码";
    }

    public String cancelReview(String memberName) {
        return "@" + memberName + "\n退码结果待确认，请联系管理员";
    }

    public String betFailed(String memberName, BigDecimal refunded) {
        return "@" + memberName + "\n下注失败\n下注金额" + number(refunded) + "已退回";
    }

    public String balanceNotEnough(String memberName, String content, BigDecimal required, BigDecimal balance) {
        return "@" + memberName + "\n【房源不足】\n" + bettingService.completeCommandsForReceipt(content)
                + "\n【此需】：" + number(required)
                + "\n【您目前】：" + number(balance);
    }

    public String duplicateBetTooSoon(String memberName) {
        return "@" + memberName + "\n相同号码间隔10秒再发";
    }

    public String betRejected(String memberName, String content, String reason) {
        if ("指令错误".equals(reason)) {
            String original = content == null ? "" : content.strip();
            return "@" + memberName + "\n[" + original + "]\n" + INVALID_COMMAND_FORMAT;
        }
        return "@" + memberName + "\n下注失败\n" + reason;
    }

    public String betReceipt(String memberName, String period, String content, int sequence, int itemCount,
                             BigDecimal amount, BigDecimal balance) {
        return betReceipt(memberName, period, content, sequence, itemCount, amount, balance, "点击退码");
    }

    public String betReceipt(String memberName, String period, String content, int sequence, int itemCount,
                             BigDecimal amount, BigDecimal balance,
                             List<LotteryBettingService.RejectedCommand> rejected) {
        if (rejected.isEmpty()) return betReceipt(memberName, period, content, sequence, itemCount, amount, balance);

        String receipt = renderBetReceipt(memberName, period, content, sequence, itemCount, amount, balance, "点击退码");

        return insertRejectedBlocks(receipt, rejectedCommandBlocks(rejected));
    }

    public String pendingBetRejections(List<LotteryBettingService.RejectedCommand> rejected) {
        return rejected.isEmpty() ? "" : rejectedCommandBlocks(rejected) + "提交中";
    }

    public String preserveBetRejections(String receipt, String previousReply) {
        if (previousReply == null || previousReply.isBlank()) return receipt;
        StringBuilder blocks = new StringBuilder();
        REJECTED_COMMAND_BLOCK.matcher(previousReply).results().forEach(match -> blocks.append(match.group()));
        return blocks.isEmpty() ? receipt : insertRejectedBlocks(receipt, blocks.toString());
    }

    private String insertRejectedBlocks(String receipt, String blocks) {
        int commandStart = receipt.indexOf('\n', receipt.indexOf('\n') + 1) + 1;
        return receipt.substring(0, commandStart) + blocks + receipt.substring(commandStart);
    }

    private String rejectedCommandBlocks(List<LotteryBettingService.RejectedCommand> rejected) {
        StringBuilder blocks = new StringBuilder();
        for (LotteryBettingService.RejectedCommand command : rejected) {
            blocks.append('[').append(command.content().replaceAll("\\R+", " ").strip()).append("]\n")
                    .append(partialRejectionReason(command)).append('\n');
        }
        return blocks.toString();
    }

    private String partialRejectionReason(LotteryBettingService.RejectedCommand command) {
        Integer code = command.error().getCode();
        if (BET_LIMIT_INVALID.getCode().equals(code)) return BET_LIMIT_INVALID.getMsg();
        if (PLAY_TYPE_DISABLED.getCode().equals(code)) return PLAY_NOT_ENABLED;
        return INVALID_COMMAND_FORMAT;
    }

    public String withoutRejectedCommands(String receipt) {
        return REJECTED_COMMAND_BLOCK.matcher(receipt).replaceAll("");
    }

    public String betReceiptAwaitingDetails(String memberName, String period, String content, int sequence,
                                            int itemCount, BigDecimal amount, BigDecimal balance) {
        return betReceipt(memberName, period, content, sequence, itemCount, amount, balance, "正在确认明细");
    }

    /** The external market returned an exact accepted count and amount, but not every row identifier yet. */
    public String betReceiptAcceptedWithoutDetails(String memberName, String period, String content, int sequence,
                                                   int itemCount, BigDecimal amount, BigDecimal balance) {
        // The internal confirmation state must not add a second, non-reference label to the saved receipt.
        return betReceipt(memberName, period, content, sequence, itemCount, amount, balance);
    }

    public String normalizeAcceptedReceipt(String receipt) {
        if (receipt == null || !receipt.contains("【户型审核成功】")) return receipt;
        String normalized = String.join("\n", receipt.replace("\r\n", "\n").lines()
                .filter(line -> !"已受理".equals(line.trim())).toList()).stripTrailing();
        return ACCEPTED_RECEIPT_COMMANDS.matcher(normalized).replaceFirst(match -> Matcher.quoteReplacement(
                match.group(1) + bettingService.completeCommandsForReceipt(match.group(2))));
    }

    private String betReceipt(String memberName, String period, String content, int sequence, int itemCount,
                              BigDecimal amount, BigDecimal balance, String action) {
        return renderBetReceipt(memberName, period, content, sequence, itemCount, amount, balance, action);
    }

    private String renderBetReceipt(String memberName, String period, String commands, int sequence, int itemCount,
                                    BigDecimal amount, BigDecimal balance, String action) {
        return "@" + memberName + "\n[挂牌时间]" + periodSuffix(period) + "\n"
                + bettingService.completeCommandsForReceipt(commands)
                + "\n【户型审核成功】√√\n【编号】" + sequence
                + "\n【套内】:" + itemCount + "\n【套外】:" + receiptMoney(amount)
                + "\n【面积】:" + receiptMoney(balance) + "\n\n" + action;
    }

    private String receiptMoney(BigDecimal value) {
        return value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    /** Group receipts use the same visible fields as the member's receipt. */
    public String publicBetReceipt(String memberName, String receipt) {
        if (receipt == null || receipt.isBlank()) {
            return "";
        }
        receipt = withoutRejectedCommands(receipt);
        if (receipt.contains("订单号")) {
            return "@" + memberName + "\n下注成功"
                    + (receipt.contains("点击退码") ? "\n点击退码" : "");
        }
        List<String> visible = new ArrayList<>();
        for (String line : receipt.split("\\R")) {
            String normalized = line.trim();
            if (normalized.equals("正在确认明细")
                    || normalized.startsWith("可用积分")
                    || normalized.startsWith("余额")) {
                continue;
            }
            visible.add(line);
        }
        String result = String.join("\n", visible).trim();
        return result.isEmpty() ? "@" + memberName + "\n下注成功" : result;
    }

    public String drawSourceStale(String memberName) {
        return "@" + memberName + "\n开奖数据异常，当前暂停下注";
    }

    public String settlement(String memberName, List<String> winningLines, BigDecimal memberPayout,
                             BigDecimal currentBalance) {
        return "【" + memberName + "】入住：\n" + String.join("\n", winningLines)
                + "\n合房费：" + number(memberPayout)
                + "\n【当前面积】：" + number(currentBalance);
    }

    public String payoutSummary(BigDecimal periodPayout) {
        return "【本次总派送】：" + number(periodPayout);
    }

    public String payoutSummary(List<String> memberSettlements, BigDecimal periodPayout) {
        List<String> visible = memberSettlements == null ? List.of() : memberSettlements.stream()
                .filter(item -> item != null && !item.isBlank())
                .toList();
        if (visible.isEmpty()) {
            return payoutSummary(periodPayout);
        }
        return String.join("\n--------\n", visible)
                + "\n--------\n" + payoutSummary(periodPayout);
    }

    String number(BigDecimal value) {
        if (value == null || value.signum() == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private String periodSuffix(String period) {
        if (period == null) {
            return "";
        }
        return period.length() <= 3 ? period : period.substring(period.length() - 3);
    }
}
