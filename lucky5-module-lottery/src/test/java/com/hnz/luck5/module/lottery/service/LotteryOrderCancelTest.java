package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MarketRouteItemDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MessageDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.dataobject.IssueDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SwitchSettingDO;
import com.hnz.luck5.module.lottery.controller.app.vo.LotteryRoomReqVO;
import com.hnz.luck5.module.lottery.controller.admin.vo.LotteryReqVO;
import com.hnz.luck5.module.lottery.dal.mysql.IssueMapper;
import com.hnz.luck5.module.lottery.dal.mysql.LinkConfigMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MarketRouteItemMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MessageMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OperationLogMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OrderMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SwitchSettingMapper;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LotteryOrderCancelTest {

    @BeforeAll
    static void initializeTableMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-order-cancel-order-test"),
                OrderDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-order-cancel-member-test"),
                MemberDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-order-cancel-message-test"),
                MessageDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-order-cancel-route-test"),
                MarketRouteItemDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-order-cancel-issue-test"),
                IssueDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-order-cancel-switch-test"),
                SwitchSettingDO.class);
    }

    private LotteryServiceImpl service;
    private OrderMapper orderMapper;
    private MemberMapper memberMapper;
    private MessageMapper messageMapper;
    private IssueMapper issueMapper;
    private SwitchSettingMapper switchSettingMapper;
    private LinkConfigMapper linkConfigMapper;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        service = new LotteryServiceImpl();
        orderMapper = mock(OrderMapper.class);
        memberMapper = mock(MemberMapper.class);
        messageMapper = mock(MessageMapper.class);
        issueMapper = mock(IssueMapper.class);
        switchSettingMapper = mock(SwitchSettingMapper.class);
        linkConfigMapper = mock(LinkConfigMapper.class);
        ReflectionTestUtils.setField(service, "orderMapper", orderMapper);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "issueMapper", issueMapper);
        ReflectionTestUtils.setField(service, "switchSettingMapper", switchSettingMapper);
        ReflectionTestUtils.setField(service, "linkConfigMapper", linkConfigMapper);
        ReflectionTestUtils.setField(service, "issueFreshnessPolicy", new LotteryIssueFreshnessPolicy());
        ReflectionTestUtils.setField(service, "robotReplyTemplate", new LotteryRobotReplyTemplate());
        ReflectionTestUtils.setField(service, "roomMessagePolicy", new LotteryRoomMessagePolicy());
        ReflectionTestUtils.setField(service, "operationLogMapper", mock(OperationLogMapper.class));
        ReflectionTestUtils.setField(service, "balanceLedgerService", mock(LotteryBalanceLedgerService.class));
        ReflectionTestUtils.setField(service, "marketOrderStateService", mock(LotteryMarketOrderStateService.class));
        ReflectionTestUtils.setField(service, "eventPublisher", mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(service, "marketRouteItemMapper", mock(MarketRouteItemMapper.class));
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ReflectionTestUtils.setField(service, "transactionManager", transactionManager);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    void ownerCanCancelPendingPlayerOrderWithoutPlayerCancelSwitch() {
        OrderDO order = pendingOrder("PLAYER", "\u7f51\u9875\u7fa4");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("\u73a9\u5bb6A");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("100"));
        member.setVersion(0);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(messageMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(issueMapper.selectOne(any())).thenReturn(openIssue(order.getPeriod()));

        Map<String, Object> result = service.cancelOrder("O-1");

        assertThat(result)
                .containsEntry("status", "\u5df2\u9000\u7801")
                .containsEntry("refunded", new BigDecimal("100.00"));
        assertThat(member.getBalance()).isEqualByComparingTo("150.00");
        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
    }

    @Test
    void cancelOfPreClearOrderRefundsBalanceWithoutReducingNewTurnover() {
        OrderDO order = pendingOrder("PLAYER", "网页群");
        order.setPeriod("20260818059");
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(1);
        order.setCreateTime(cutoff.minusSeconds(1));
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("player");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("25"));
        member.setFlowClearedAt(cutoff);
        member.setVersion(1);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(issueMapper.selectOne(any())).thenReturn(openIssue(order.getPeriod()));

        service.cancelOrder("O-1");

        assertThat(member.getBalance()).isEqualByComparingTo("150.00");
        assertThat(member.getTotalBet()).isEqualByComparingTo("25.00");
    }

    @Test
    void ownerCanCancelPendingAutoProxyOrder() {
        OrderDO order = pendingOrder("AUTO_PROXY", "\u81ea\u52a8\u6258");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("\u865a\u62df\u6258A");
        member.setUserId(142L);
        member.setBalance(BigDecimal.ZERO);
        member.setTotalBet(new BigDecimal("100"));
        member.setVersion(0);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(messageMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(issueMapper.selectOne(any())).thenReturn(openIssue(order.getPeriod()));

        Map<String, Object> result = service.cancelOrder("O-1");

        assertThat(result)
                .containsEntry("status", "\u5df2\u9000\u7801")
                .containsEntry("refunded", new BigDecimal("100.00"));
        assertThat(member.getBalance()).isEqualByComparingTo("100.00");
        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
    }

    @Test
    void roomMemberCanCancelOwnPendingAutoProxyOrderWhenCancelIsEnabled() {
        OrderDO order = pendingOrder("AUTO_PROXY", "网页群");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("自动托A");
        member.setUserId(142L);
        member.setBalance(BigDecimal.ZERO);
        member.setTotalBet(new BigDecimal("100"));
        member.setVersion(0);
        SwitchSettingDO openCancel = new SwitchSettingDO();
        openCancel.setEnabled(true);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(switchSettingMapper.selectOne(any())).thenReturn(openCancel);
        when(issueMapper.selectOne(any())).thenReturn(openIssue(order.getPeriod()));
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(messageMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        when(memberMapper.selectOne(any())).thenReturn(member);
        LotteryRoomReqVO.Credential credential = new LotteryRoomReqVO.Credential();
        credential.setTenantId(1L);
        credential.setOpenId("member-room");
        credential.setRoomMode("GROUP");

        Map<String, Object> result = service.cancelRoomOrder("O-1", credential);

        assertThat(result).containsEntry("status", "已退码");
        assertThat(member.getBalance()).isEqualByComparingTo("100.00");
        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
        ArgumentCaptor<MessageDO> notice = ArgumentCaptor.forClass(MessageDO.class);
        verify(messageMapper).insert(notice.capture());
        assertThat(notice.getValue()).satisfies(message -> {
            assertThat(message.getCommandType()).isEqualTo("CANCEL_SUCCESS");
            assertThat(message.getContent()).isEmpty();
            assertThat(message.getExternalId()).isEqualTo("cancel-success:O-1");
            assertThat(message.getReply()).contains("【退面积】：100.00", "tui碼成功");
        });
        verify(messageMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    void cancelCommandCancelsEveryCurrentIssueOrderInThisRoom() {
        MemberDO member = commandMember();
        OrderDO first = pendingOrder("PLAYER", "网页群");
        OrderDO second = pendingOrder("PLAYER", "网页群");
        second.setId("O-2");
        second.setAmount(new BigDecimal("25"));
        second.setFollowId("F-1");
        IssueDO issue = openIssue(first.getPeriod());
        issue.setOpenedAt(LocalDateTime.now().minusSeconds(10));
        SwitchSettingDO openCancel = new SwitchSettingDO();
        openCancel.setEnabled(true);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(orderMapper.selectList(any())).thenReturn(List.of(first, second));
        when(orderMapper.selectById("O-1")).thenReturn(first);
        when(orderMapper.selectById("O-2")).thenReturn(second);
        when(issueMapper.selectOne(any())).thenReturn(issue);
        when(switchSettingMapper.selectOne(any())).thenReturn(openCancel);
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        Map<String, Object> response = service.processIncomingMessage(command("取消"));

        assertThat(response.get("reply")).asString().contains("已退码2笔");
        assertThat(member.getBalance()).isEqualByComparingTo("175.00");
        ArgumentCaptor<Wrapper> selected = ArgumentCaptor.forClass(Wrapper.class);
        verify(orderMapper).selectList(selected.capture());
        assertThat(selected.getValue().getSqlSegment()).contains("member_id", "source", "period", "status")
                .doesNotContain("follow_id");
        assertThat(((com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<?>) selected.getValue())
                .getParamNameValuePairs().values()).contains(first.getPeriod())
                .doesNotContain("old-client-period");
    }

    @Test
    void stopCommandOnlyCancelsCurrentIssueFollowOrdersAcrossRooms() {
        MemberDO member = commandMember();
        OrderDO followOrder = pendingOrder("PLAYER", "私聊");
        followOrder.setFollowId("F-PRIVATE");
        IssueDO issue = openIssue(followOrder.getPeriod());
        issue.setOpenedAt(LocalDateTime.now().minusSeconds(10));
        SwitchSettingDO openCancel = new SwitchSettingDO();
        openCancel.setEnabled(true);
        LotteryPlayerFollowService followService = mock(LotteryPlayerFollowService.class);
        ReflectionTestUtils.setField(service, "playerFollowService", followService);
        when(followService.stop(member)).thenReturn(2);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(orderMapper.selectList(any())).thenReturn(List.of(followOrder));
        when(orderMapper.selectById("O-1")).thenReturn(followOrder);
        when(issueMapper.selectOne(any())).thenReturn(issue);
        when(switchSettingMapper.selectOne(any())).thenReturn(openCancel);
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        Map<String, Object> response = service.processIncomingMessage(command("停止"));

        assertThat(response.get("reply")).asString().contains("所有跟单已停止", "已退码1笔");
        ArgumentCaptor<Wrapper> selected = ArgumentCaptor.forClass(Wrapper.class);
        verify(orderMapper).selectList(selected.capture());
        assertThat(selected.getValue().getSqlSegment()).contains("member_id", "period", "follow_id")
                .doesNotContain("source");
    }

    @Test
    void confirmedMarketOrderWithoutExternalBetIdsRefundsLocallyBeforeExternalCancel() {
        OrderDO order = pendingOrder("PLAYER", "网页群");
        order.setDeliveryMode("MARKET_ADAPTER");
        order.setMarketStatus("CONFIRMED");
        order.setMarketError("已受理但未取得逐注编号");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("玩家A");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("100"));
        member.setVersion(0);
        MarketRouteItemDO route = new MarketRouteItemDO();
        route.setOrderId("O-1");
        route.setUserId(142L);
        route.setMarketAmount(new BigDecimal("100"));
        route.setMarketBetId("");
        MarketRouteItemMapper routeMapper = mock(MarketRouteItemMapper.class);
        Wa55MarketOrderClient marketClient = mock(Wa55MarketOrderClient.class);
        ReflectionTestUtils.setField(service, "marketRouteItemMapper", routeMapper);
        ReflectionTestUtils.setField(service, "marketOrderClient", marketClient);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(marketClient.isRealWritesEnabled()).thenReturn(true);
        when(routeMapper.selectList(any())).thenReturn(java.util.List.of(route));
        when(issueMapper.selectOne(any())).thenReturn(openIssue(order.getPeriod()));

        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        assertThat(service.cancelOrder("O-1")).containsEntry("status", "已退码");
        assertThat(order.getMarketStatus()).isEqualTo("CANCEL_REQUESTED");
        assertThat(member.getBalance()).isEqualByComparingTo("150.00");
        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
    }

    @Test
    void marketSubmissionInProgressDoesNotDelayLocalRefund() {
        OrderDO order = pendingOrder("PLAYER", "网页群");
        order.setDeliveryMode("MARKET_ADAPTER");
        order.setMarketStatus("SUBMITTING");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("100"));
        member.setVersion(0);
        Wa55MarketOrderClient marketClient = mock(Wa55MarketOrderClient.class);
        LotteryMarketOrderStateService stateService = mock(LotteryMarketOrderStateService.class);
        ReflectionTestUtils.setField(service, "marketOrderClient", marketClient);
        ReflectionTestUtils.setField(service, "marketOrderStateService", stateService);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(issueMapper.selectOne(any())).thenReturn(openIssue(order.getPeriod()));
        when(marketClient.isRealWritesEnabled()).thenReturn(true);
        when(orderMapper.update(any(OrderDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(memberMapper.update(any(MemberDO.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        assertThat(service.cancelOrder("O-1")).containsEntry("status", "已退码");
        assertThat(order.getMarketStatus()).isEqualTo("CANCEL_REQUESTED");
        assertThat(member.getBalance()).isEqualByComparingTo("150.00");
        verify(messageMapper).insert(any(MessageDO.class));
    }

    @Test
    void drawnOrderCancellationFailsWithoutReplacingOriginalReceipt() {
        OrderDO order = pendingOrder("PLAYER", "网页群");
        order.setPeriod("20260812132");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("玩家A");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("100"));
        member.setVersion(0);
        IssueDO issue = new IssueDO();
        issue.setPeriod(order.getPeriod());
        issue.setStatus("DRAWN");
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(issueMapper.selectOne(any())).thenReturn(issue);

        assertThatThrownBy(() -> service.cancelOrder("O-1"))
                .hasMessageContaining("不符合退码条件");

        verifyNoInteractions(messageMapper);
        assertThat(member.getBalance()).isEqualByComparingTo("50");
        assertThat(member.getTotalBet()).isEqualByComparingTo("100");
    }

    @Test
    void cancellationFailsAfterOfficialCutoffEvenWhenOrderIsNotSettled() {
        OrderDO order = pendingOrder("PLAYER", "网页群");
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("玩家A");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("100"));
        IssueDO issue = openIssue(order.getPeriod());
        issue.setSourceObservedAt(LocalDateTime.now().minusSeconds(2));
        issue.setRemainingSeconds(1);
        when(orderMapper.selectById("O-1")).thenReturn(order);
        when(memberMapper.selectById("M-1")).thenReturn(member);
        when(issueMapper.selectOne(any())).thenReturn(issue);

        assertThatThrownBy(() -> service.cancelOrder("O-1"))
                .hasMessageContaining("不符合退码条件");

        verifyNoInteractions(messageMapper);
        assertThat(member.getBalance()).isEqualByComparingTo("50");
        assertThat(member.getTotalBet()).isEqualByComparingTo("100");
    }

    private OrderDO pendingOrder(String orderType, String source) {
        OrderDO order = new OrderDO();
        order.setId("O-1");
        order.setUserId(142L);
        order.setMemberId("M-1");
        order.setMemberName("\u73a9\u5bb6A");
        order.setStatus("\u672a\u5f00\u5956");
        order.setOrderType(orderType);
        order.setSource(source);
        order.setPeriod("20260818240");
        order.setDeliveryMode("LOCAL_ONLY");
        order.setAmount(new BigDecimal("100"));
        order.setVersion(0);
        return order;
    }

    private MemberDO commandMember() {
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("玩家A");
        member.setUserId(142L);
        member.setBalance(new BigDecimal("50"));
        member.setTotalBet(new BigDecimal("125"));
        member.setVersion(0);
        return member;
    }

    private LotteryReqVO.IncomingMessage command(String content) {
        LotteryReqVO.IncomingMessage request = new LotteryReqVO.IncomingMessage();
        request.setMemberId("M-1");
        request.setContent(content);
        request.setChannel("网页群");
        request.setPeriod("old-client-period");
        return request;
    }

    private IssueDO openIssue(String period) {
        IssueDO issue = new IssueDO();
        issue.setUserId(142L);
        issue.setPeriod(period);
        issue.setStatus("OPEN");
        issue.setServerTime(LocalDateTime.now());
        issue.setSourceObservedAt(LocalDateTime.now());
        issue.setRemainingSeconds(60);
        return issue;
    }
}
