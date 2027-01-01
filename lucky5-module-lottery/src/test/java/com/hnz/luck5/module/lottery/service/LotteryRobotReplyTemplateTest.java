package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.AmountRecordDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryRobotReplyTemplateTest {

    private final LotteryRobotReplyTemplate template = new LotteryRobotReplyTemplate();

    @Test
    void shouldShowOnlyTheRequestedMembersTransferHistory() {
        AmountRecordDO approved = new AmountRecordDO();
        approved.setCreateTime(LocalDateTime.of(2026, 11, 8, 10, 30));
        approved.setType("上分");
        approved.setAmount(new BigDecimal("100.00"));
        approved.setStatus("已通过");
        AmountRecordDO pending = new AmountRecordDO();
        pending.setCreateTime(LocalDateTime.of(2026, 11, 7, 22, 5));
        pending.setType("下分");
        pending.setAmount(new BigDecimal("20.50"));
        pending.setStatus("待审核");

        assertThat(template.amountHistory("阿杰", List.of(approved, pending)))
                .isEqualTo("@阿杰\n最近上下分：\n11-08 10:30 上分：100（已通过）"
                        + "\n11-07 22:05 下分：20.5（待审核）");
        assertThat(template.amountHistory("阿杰", List.of())).isEqualTo("@阿杰\n暂无上下分记录");
    }

    @Test
    void shouldFormatFlowAndFlowRebateLikeReferenceRoom() {
        assertThat(template.flow("阿杰", new BigDecimal("420"), new BigDecimal("400"),
                new BigDecimal("20")))
                .isEqualTo("@阿杰\n累计流水：420.00，普通：400.00，龙虎：20.00");
        assertThat(template.flowRebate("阿杰", new BigDecimal("100"), new BigDecimal("20"),
                new BigDecimal("1"), new BigDecimal("0.4"), new BigDecimal("11866.4")))
                .isEqualTo("@阿杰\n可返流水：120.00，普通：100.00，龙虎：20.00"
                        + "\n返还水：1.400，普通：1.000，龙虎：0.400\n目前：11866.40");
    }

    @Test
    void shouldFormatBetReceiptLikeReferenceRobot() {
        assertThat(template.betReceipt("露露", "20260809194", "654倒二定各10", 3, 36,
                new BigDecimal("360.00"), new BigDecimal("26764.45")))
                .isEqualTo("@露露\n[挂牌时间]194\n654倒二定各10\n【户型审核成功】√√"
                        + "\n【编号】3\n【套内】:36\n【套外】:360.0\n【面积】:26764.45"
                        + "\n\n点击退码");
    }

    @Test
    void receiptsKeepThePlayersOriginalCommand() {
        String combined = "2501各2,5201各2,2015各2";
        assertThat(template.betReceipt("玩家2", "20260809194", combined, 2, 3,
                new BigDecimal("6"), new BigDecimal("100")))
                .contains("[挂牌时间]194\n" + combined + "\n【户型审核成功】");

        String command = "取兄弟含12345千 870924135百012345789十071245689"
                + "千百十尾合712345689千百十合017345689百十个合1234567890"
                + "二数合2345三数合56789除对数27取值10-28四定各0.1";
        String reply = template.betReceiptAcceptedWithoutDetails("玩家", "20261229216", command, 3, 2_662,
                new BigDecimal("266.2"), new BigDecimal("1609.21"));
        assertThat(reply).contains("[挂牌时间]216\n" + command + "\n【户型审核成功】");
        assertThat(template.publicBetReceipt("玩家", reply)).contains(command);
        assertThat(template.balanceNotEnough("玩家2", combined, new BigDecimal("6"), BigDecimal.ONE))
                .contains("\n" + combined + "\n");
    }

    @Test
    void receiptsCompleteOnlyTheSharedPartsOfShorthandCommands() {
        String content = "1167\n1667\n1677倒4定各3";
        String complete = "1167倒4定各3\n1667倒4定各3\n1677倒4定各3";
        BigDecimal total = new BigDecimal("108");
        BigDecimal balance = new BigDecimal("7633.20");
        String receipt = template.betReceipt("李四", "20261229258", content, 4, 36, total, balance);
        assertThat(receipt).contains("\n" + complete + "\n【户型审核成功】", "【套内】:36", "【套外】:108.0");
        assertThat(template.publicBetReceipt("李四", receipt)).contains(complete);
        assertThat(template.balanceNotEnough("李四", content, total, BigDecimal.ONE))
                .contains("\n" + complete + "\n【此需】：108");
        assertThat(template.normalizeAcceptedReceipt(receipt.replace(complete, content))).isEqualTo(receipt);

        assertThat(template.betReceipt("小男孩", "20261219276", "221\n226\n225上奖四定各0.5", 2, 318,
                new BigDecimal("159"), new BigDecimal("8054.88")))
                .contains("\n221上奖四定各0.5\n226上奖四定各0.5\n225上奖四定各0.5\n【户型审核成功】");
        assertThat(template.betReceipt("玩家", "20261229258", "133652769倒三定\n1365537690倒四定各1", 1, 2_382,
                new BigDecimal("2382"), balance))
                .contains("\n133652769倒三定各1\n1365537690倒四定各1\n【户型审核成功】");
    }

    @Test
    void acceptedBatchUsesTheSameReceiptWithoutAnExtraStateLabel() {
        String expected = template.betReceipt("玩家", "20260928236", "1234各1", 1, 1,
                BigDecimal.ONE, new BigDecimal("99"));
        assertThat(template.betReceiptAcceptedWithoutDetails("玩家", "20260928236", "1234各1", 1, 1,
                BigDecimal.ONE, new BigDecimal("99"))).isEqualTo(expected).doesNotContain("已受理");
        assertThat(template.normalizeAcceptedReceipt(expected + "\n已受理")).isEqualTo(expected);
        assertThat(template.normalizeAcceptedReceipt(expected + "\n已受理\n已退码"))
                .isEqualTo(expected + "\n已退码");
        assertThat(template.normalizeAcceptedReceipt("玩家说已受理")).isEqualTo("玩家说已受理");
    }

    @Test
    void shouldShowAreaAndCancelActionInPublicGroupReceipt() {
        String privateReceipt = template.betReceipt("露露", "20260809194", "654倒二定各10", 3, 36,
                new BigDecimal("360"), new BigDecimal("26764.45"));

        assertThat(template.publicBetReceipt("露露", privateReceipt))
                .contains("@露露\n[挂牌时间]194\n654倒二定各10\n【户型审核成功】√√",
                        "【编号】3", "【套内】:36", "【套外】:360.0", "【面积】:26764.45", "点击退码")
                .doesNotContain("共 36 注", "合计 360.00");
        assertThat(template.publicBetReceipt("露露", "下注成功，订单号 O1001"))
                .isEqualTo("@露露\n下注成功");
        assertThat(template.publicBetReceipt("露露", "下注成功，订单号 O1001\n点击退码"))
                .isEqualTo("@露露\n下注成功\n点击退码");
        assertThat(template.publicBetReceipt("露露", "")).isEmpty();

        String awaitingDetails = template.betReceiptAwaitingDetails("露露", "20260809194",
                "654倒二定各10", 3, 36, new BigDecimal("360"), new BigDecimal("26764.45"));
        assertThat(template.publicBetReceipt("露露", awaitingDetails))
                .contains("【面积】:26764.45")
                .doesNotContain("正在确认明细");
    }

    @Test
    void shouldReplaceCancelActionOnOriginalBetReceipt() {
        String receipt = template.betReceipt("玩家2", "20260812153", "三现全倒112各2", 4, 1,
                new BigDecimal("2"), new BigDecimal("43"));

        assertThat(template.cancelSucceeded(receipt))
                .isEqualTo("@玩家2\n[挂牌时间]153\n三现全倒112各2\n【户型审核成功】√√"
                        + "\n【编号】4\n【套内】:1\n【套外】:2.0\n【面积】:43.00"
                        + "\n\n已退码")
                .doesNotContain("退码成功：");
        assertThat(template.cancelSucceeded(template.cancelSucceeded(receipt)))
                .isEqualTo(template.cancelSucceeded(receipt));
        assertThat(template.cancelSucceeded(receipt + "\n已退码"))
                .isEqualTo(template.cancelSucceeded(receipt));
    }

    @Test
    void shouldRenderRefundReceiptWithFullIssueAndBalanceAfterRefund() {
        String receipt = template.cancelSuccessReceipt("晓琳", "20261015268", 12,
                "5962033785962倒四定各0.1", 3000, new BigDecimal("300"),
                new BigDecimal("19451.6"));

        assertThat(receipt).isEqualTo("@晓琳\n[挂牌时间]20261015268\n【编号】： 12"
                + "\n5962033785962倒四定各0.1\n【套内】：3000"
                + "\n【退面积】：300.0\n【面积】：19451.60\ntui碼成功");
        assertThat(template.cancelSucceeded(receipt)).isEqualTo(receipt);
    }

    @Test
    void shouldOnlyExposeFinalBetOutcomeToPlayer() {
        assertThat(template.betReceiptAwaitingDetails("露露", "20260809194", "654倒二定各10", 3, 36,
                new BigDecimal("360.00"), new BigDecimal("26764.45")))
                .isEqualTo("@露露\n[挂牌时间]194\n654倒二定各10\n【户型审核成功】√√"
                        + "\n【编号】3\n【套内】:36\n【套外】:360.0\n【面积】:26764.45"
                        + "\n\n正在确认明细")
                .doesNotContain("盘口", "外盘");
        assertThat(template.betFailed("露露", new BigDecimal("360.00")))
                .isEqualTo("@露露\n下注失败\n下注金额360已退回")
                .doesNotContain("盘口", "外盘", "核对");
        assertThat(template.cancelPending("O1001")).isEmpty();
        assertThat(template.cancelRejected("露露"))
                .isEqualTo("@露露\n退码失败，当前订单不能退码")
                .doesNotContain("盘口", "外盘");
        assertThat(template.cancelReview("露露"))
                .isEqualTo("@露露\n退码结果待确认，请联系管理员")
                .doesNotContain("盘口", "外盘");
        assertThat(template.balanceNotEnough("露露", "654倒二定各10", new BigDecimal("360"),
                new BigDecimal("131")))
                .isEqualTo("@露露\n【房源不足】\n654倒二定各10\n【此需】：360\n【您目前】：131")
                .doesNotContain("盘口", "外盘");
        assertThat(template.marketBalanceNotEnough("露露", new BigDecimal("2823.7"),
                new BigDecimal("986.1")))
                .isEqualTo("@露露\n【交课本失败】"
                        + "\n————————————\n【面积】：2823.7"
                        + "\n会员可用余额不足，剩余可用余额"
                        + "\n=986.1，本次共投=2823.7")
                .doesNotContain("盘口", "外盘");
        assertThat(template.duplicateBetTooSoon("好心情"))
                .isEqualTo("@好心情\n相同号码间隔10秒再发");
        assertThat(template.betRejected("露露", "大1各1", "当前玩法暂不可用"))
                .isEqualTo("@露露\n下注失败\n当前玩法暂不可用")
                .doesNotContain("盘口", "外盘");
        assertThat(template.betRejected("财神爷", "大大小小小小各1", "指令错误"))
                .isEqualTo("@财神爷\n[大大小小小小各1]\n交房源样式错误");
        assertThat(template.betRejected("好心情", "1上奖各100000", "超过限额"))
                .isEqualTo("@好心情\n[1上奖各100000]\n超过限额");
    }

    @Test
    void shouldFormatClosedAndAmountReplies() {
        assertThat(template.roomClosed("旺旺杀米米")).isEqualTo("@旺旺杀米米\n机器人尚未启动，请联系老师");
        assertThat(template.periodClosed("旺旺杀米米")).isEqualTo("@旺旺杀米米\n已结束");
        assertThat(template.amountPending("旺旺杀米米")).isEqualTo("@旺旺杀米米\n请稍后");
        assertThat(template.adminTransfer("小男孩", "上分", new BigDecimal("3800.00"),
                new BigDecimal("3818.47")))
                .isEqualTo("@小男孩\n加油：3800\n现在:3818.47");
        assertThat(template.adminTransfer("小男孩", "下分", new BigDecimal("800.00"),
                new BigDecimal("3018.47")))
                .isEqualTo("@小男孩\n减油：800\n现在:3018.47");
        assertThat(template.amountAudited("旺旺杀米米", "上分", new BigDecimal("100.00"),
                "已通过", new BigDecimal("65393.87")))
                .isEqualTo("@旺旺杀米米\n审批通过[加油100.00]\n现在:65393.87");
        assertThat(template.amountAudited("稳住能赢", "上分", new BigDecimal("300.00"),
                "已通过", new BigDecimal("429.60")))
                .isEqualTo("@稳住能赢\n审批通过[加油300.00]\n现在:429.60");
        assertThat(template.amountAudited("旺旺杀米米", "下分", new BigDecimal("50.00"),
                "已拒绝", new BigDecimal("65393.87")))
                .isEqualTo("@旺旺杀米米\n下分审核不通过[下50]");
    }

    @Test
    void shouldFormatSettlementLikeReferenceRobot() {
        List<Integer> drawDigits = List.of(1, 3, 7, 5, 9);
        assertThat(template.settlementWinningLine("13", drawDigits, BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("13XX，套数1，房费9");
        assertThat(template.settlementWinningLine("17", drawDigits, BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("1X7X，套数1，房费9");
        assertThat(template.settlementWinningLine("37", drawDigits, BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("X37X，套数1，房费9");
        assertThat(template.settlementWinningLine("75", drawDigits, BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("XX75，套数1，房费9");
        assertThat(template.settlementWinningLine("31", drawDigits, BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("13XX，套数1，房费9");
        assertThat(template.settlementWinningLine("11", List.of(1, 3, 1, 5, 9),
                BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("1X1X，套数1，房费9");
        List<Integer> screenshotDraw = List.of(1, 3, 3, 7, 5);
        assertThat(template.displayResultSelection("37", screenshotDraw, true)).isEqualTo("X3X7");
        assertThat(template.displayResultSelection("13", screenshotDraw, true)).isEqualTo("13XX");
        assertThat(template.displayResultSelection("17", screenshotDraw, true)).isEqualTo("1XX7");
        assertThat(template.displayResultSelection("03", drawDigits, false)).isEqualTo("03XX");
        assertThat(template.displayResultSelection("17", drawDigits, true)).isEqualTo("1X7X");
        assertThat(template.displayResultSelection("6XX4", drawDigits, false)).isEqualTo("6XX4");
        assertThat(template.settlementWinningLine("6", BigDecimal.ONE, new BigDecimal("9")))
                .isEqualTo("6XXX，套数1，房费9");
        assertThat(template.settlementWinningLine("64", new BigDecimal("10"), new BigDecimal("960")))
                .isEqualTo("64XX，套数10，房费960");
        assertThat(template.settlementWinningLine("642", BigDecimal.ONE, new BigDecimal("96")))
                .isEqualTo("642X，套数1，房费96");
        assertThat(template.settlementWinningLine("6XX4", new BigDecimal("10"), new BigDecimal("960")))
                .isEqualTo("6XX4，套数10，房费960");
        assertThat(template.settlementWinningLine("64", BigDecimal.ONE, new BigDecimal("19.2")))
                .isEqualTo("64XX，套数1，房费19.2");
        assertThat(template.settlementWinningLine("6XXX4", BigDecimal.ONE, new BigDecimal("96")))
                .isEqualTo("6XXX4，套数1，房费96");
        assertThat(template.settlementWinningLine("龙", BigDecimal.ONE, new BigDecimal("1.95")))
                .isEqualTo("龙，套数1，房费1.95");
        assertThat(template.settlement("波陆秀", List.of("57XX，套数10，房费960", "X75X，套数10，房费960"),
                new BigDecimal("1920.00"), new BigDecimal("29132.52"), new BigDecimal("31052.52")))
                .isEqualTo("【波陆秀】入住：\n57XX，套数10，房费960\nX75X，套数10，房费960"
                        + "\n合房费：1920\n【面积】：29132.52\n【中介费】：31052.52");
        assertThat(template.payoutSummary(new BigDecimal("6720.00")))
                .isEqualTo("【本次总派送】：6720");
        assertThat(template.payoutSummary(BigDecimal.ZERO))
                .isEqualTo("【本次总派送】：0");
        assertThat(template.payoutSummary(List.of(
                "【波陆秀】入住：\n57XX，套数10，房费960\n合房费：960\n【面积】：30092.52\n【中介费】：31052.52",
                "【露露】入住：\n654X，套数5，房费480\n合房费：480\n【面积】：3894.1\n【中介费】：4374.1"),
                new BigDecimal("1440.00")))
                .isEqualTo("【波陆秀】入住：\n57XX，套数10，房费960\n合房费：960\n【面积】：30092.52\n【中介费】：31052.52"
                        + "\n\n--------\n【露露】入住：\n654X，套数5，房费480\n合房费：480\n【面积】：3894.1\n【中介费】：4374.1"
                        + "\n\n--------\n【本次总派送】：1440");
    }

    @Test
    void shouldFormatDrawNumberBeforeImageWithoutDragonTiger() {
        assertThat(template.drawResult("20261117195", "85794"))
                .isEqualTo("^^--| 195房间号-8|5|7|9|4");
    }

    @Test
    void shouldMarkCurrentNumbersInPayoutsAndPreservePositionPlaceholders() {
        BigDecimal amount = BigDecimal.ONE;
        BigDecimal payout = BigDecimal.valueOf(9);
        List<String> lines = List.of(
                template.settlementWinningLine("二字现", "05XX", null, amount, payout),
                template.settlementWinningLine("三字现", "04x7", null, amount, payout),
                template.settlementWinningLine("四字现", "4567", null, amount, payout),
                template.settlementWinningLine("二定位", "05XX", null, amount, payout),
                template.settlementWinningLine("四定位", "4567", null, amount, payout),
                template.settlementWinningLine("五位二定", "XXX57", null, amount, payout));
        assertThat(lines).containsExactly(
                "05现，套数1，房费9", "047现，套数1，房费9", "4567现，套数1，房费9",
                "05XX，套数1，房费9", "4567，套数1，房费9", "XXX57，套数1，房费9");
        assertThat(template.settlementWinningLine("四条", "5555", null, amount, payout))
                .isEqualTo("5555，套数1，房费9");
        List<Integer> drawDigits = List.of(1, 3, 7, 5, 9);
        assertThat(template.settlementWinningLine("二定位", "17", drawDigits, amount, payout))
                .isEqualTo("1X7X，套数1，房费9");
        assertThat(template.settlementWinningLine("二字现", "17", drawDigits, amount, payout))
                .isEqualTo("17现，套数1，房费9");
    }

    @Test
    void shouldFormatBalanceProfitAndPeriodSummaryLikeReferenceRobot() {
        assertThat(template.balance("露露", List.of(
                new LotteryRobotReplyTemplate.CurrentOrder("20260809194", "654倒二定各10", true),
                new LotteryRobotReplyTemplate.CurrentOrder("20260809194", "千12百34二定各1", false)),
                new BigDecimal("4374.10")))
                .isEqualTo("@露露\n【目前房源】：\n[挂牌时间]194\n654倒二定各10"
                        + "\n【状态】:房源已录入成功✓✓\n\n千12百34二定各1"
                        + "\n【状态】:正在确认明细\n\n【您目前】：\n4374.1");
        assertThat(template.balance("小男孩", List.of(
                new LotteryRobotReplyTemplate.CurrentOrder("20261219281",
                        "221\n226\n225上奖四定各0.5", true),
                new LotteryRobotReplyTemplate.CurrentOrder("20261219281", "0021倒各3", true)),
                new BigDecimal("8054.88")))
                .isEqualTo("@小男孩\n【目前房源】：\n[挂牌时间]281"
                        + "\n221上奖四定各0.5\n【状态】:房源已录入成功✓✓"
                        + "\n\n226上奖四定各0.5\n【状态】:房源已录入成功✓✓"
                        + "\n\n225上奖四定各0.5\n【状态】:房源已录入成功✓✓"
                        + "\n\n0021倒各3\n【状态】:房源已录入成功✓✓"
                        + "\n\n【您目前】：\n8054.88");
        assertThat(template.balance("测试01", List.of(), new BigDecimal("10000")))
                .isEqualTo("@测试01\n【目前房源】：\n目前无房源\n【您目前】：\n10000");
        assertThat(template.profitLoss("露露", new BigDecimal("1265.70")))
                .isEqualTo("@露露\nyk：1265.7");
        assertThat(template.periodSummary(List.of("[露露]654倒二定各10", "[露露]654倒二定各10")))
                .isEqualTo("本期成功订单\n[露露]654倒二定各10\n[露露]654倒二定各10\n------------");
    }
}
