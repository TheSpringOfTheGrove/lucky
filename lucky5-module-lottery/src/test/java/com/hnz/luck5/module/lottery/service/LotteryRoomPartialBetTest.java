package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.controller.app.vo.LotteryRoomReqVO;
import com.hnz.luck5.module.lottery.dal.dataobject.*;
import com.hnz.luck5.module.lottery.dal.mysql.*;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LotteryRoomPartialBetTest {

    @Test
    void roomMessageDebitsOnlyAcceptedCommandsAndPersistsTheMixedReceipt() {
        var configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "room-bet-member"), MemberDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "room-bet-issue"), IssueDO.class);
        LotteryServiceImpl service = new LotteryServiceImpl();
        MemberMapper members = mock(MemberMapper.class);
        MessageMapper messages = mock(MessageMapper.class);
        IssueMapper issues = mock(IssueMapper.class);
        SystemStateMapper state = mock(SystemStateMapper.class);
        LotteryConfigMapper configs = mock(LotteryConfigMapper.class);
        SwitchSettingMapper switches = mock(SwitchSettingMapper.class);
        OddMapper odds = mock(OddMapper.class);
        OrderMapper orders = mock(OrderMapper.class);
        LotteryBatchInsertService items = mock(LotteryBatchInsertService.class);
        LotteryBalanceLedgerService ledger = mock(LotteryBalanceLedgerService.class);
        LotteryDuplicateBetGuard duplicate = mock(LotteryDuplicateBetGuard.class);
        LotteryRobotReplyTemplate template = new LotteryRobotReplyTemplate();
        ReflectionTestUtils.setField(service, "memberMapper", members);
        ReflectionTestUtils.setField(service, "messageMapper", messages);
        ReflectionTestUtils.setField(service, "issueMapper", issues);
        ReflectionTestUtils.setField(service, "systemStateMapper", state);
        ReflectionTestUtils.setField(service, "lotteryConfigMapper", configs);
        ReflectionTestUtils.setField(service, "switchSettingMapper", switches);
        ReflectionTestUtils.setField(service, "linkConfigMapper", mock(LinkConfigMapper.class));
        ReflectionTestUtils.setField(service, "drawMapper", mock(DrawMapper.class));
        ReflectionTestUtils.setField(service, "oddMapper", odds);
        ReflectionTestUtils.setField(service, "orderMapper", orders);
        ReflectionTestUtils.setField(service, "operationLogMapper", mock(OperationLogMapper.class));
        ReflectionTestUtils.setField(service, "batchInsertService", items);
        ReflectionTestUtils.setField(service, "balanceLedgerService", ledger);
        ReflectionTestUtils.setField(service, "duplicateBetGuard", duplicate);
        ReflectionTestUtils.setField(service, "issueFreshnessPolicy", mock(LotteryIssueFreshnessPolicy.class));
        ReflectionTestUtils.setField(service, "roomMessagePolicy", new LotteryRoomMessagePolicy());
        ReflectionTestUtils.setField(service, "bettingService", new LotteryBettingService());
        ReflectionTestUtils.setField(service, "robotReplyTemplate", template);

        MemberDO member = new MemberDO().setId("M-1").setOpenId("room-credential").setName("玩家")
                .setBalance(new BigDecimal("100.00"));
        member.setUserId(7L);
        when(members.selectOne(any())).thenReturn(member);
        when(members.selectById(member.getId())).thenReturn(member);
        when(members.update(isNull(), any())).thenReturn(1);
        when(state.selectOne(any())).thenReturn(new SystemStateDO().setRoomOpen(true));
        when(configs.selectOne(any())).thenReturn(new LotteryConfigDO().setBossMode(true));
        when(switches.selectOne(any())).thenReturn(new SwitchSettingDO().setEnabled(true));
        when(odds.selectList(any())).thenReturn(List.of(
                new OddDO().setCode("regex4d").setStatus("启用").setRate(new BigDecimal("9600"))));
        when(issues.selectOne(any())).thenReturn(new IssueDO().setId(1L).setStatus("OPEN")
                .setOpenedAt(LocalDateTime.now()));
        when(issues.update(isNull(), any())).thenReturn(1);
        when(orders.selectObjs(any())).thenReturn(List.of(0));
        when(messages.insert(any(MessageDO.class))).thenAnswer(invocation -> {
            invocation.<MessageDO>getArgument(0).setId(42L);
            return 1;
        });

        LotteryRoomReqVO.Message request = new LotteryRoomReqVO.Message();
        request.setTenantId(1L);
        request.setOpenId(member.getOpenId());
        request.setPeriod("20261228258");
        request.setContent("1234各1,格式错误各1,5678各2,1234各1");
        Map<String, Object> result = service.processRoomMessage(request);

        assertThat(result).containsEntry("commandType", "BET").containsEntry("itemCount", 3)
                .containsEntry("amount", new BigDecimal("4.00")).containsEntry("balance", new BigDecimal("96.00"));
        ArgumentCaptor<OrderDO> order = ArgumentCaptor.forClass(OrderDO.class);
        verify(orders).insert(order.capture());
        String accepted = "1234各1\n5678各2\n1234各1";
        assertThat(order.getValue().getContent()).isEqualTo(accepted);
        verify(duplicate).check(member, accepted);
        verify(ledger).recordAppliedChange(eq(member), eq(new BigDecimal("100.00")), eq(new BigDecimal("96.00")),
                eq(LotteryBalanceLedgerService.BET_DEBIT), eq(order.getValue().getId()), eq("玩家"), contains(accepted));
        verify(items).insertBetItems(eq(1L), argThat(snapshots -> snapshots.size() == 3
                && snapshots.stream().noneMatch(item -> item.getSnapshotJson().contains("格式错误"))));
        ArgumentCaptor<MessageDO> message = ArgumentCaptor.forClass(MessageDO.class);
        verify(messages).insert(message.capture());
        assertThat(message.getValue().getContent()).isEqualTo(request.getContent());
        String reply = message.getValue().getReply();
        assertThat(result).containsEntry("reply", reply);
        assertThat(reply).contains("【入住时间】258\n[格式错误各1]\n交房源样式错误\n" + accepted,
                "【室内】:3\n【室外】:4.00\n【面积】:96.00", "点击退码");
        assertThat(template.publicBetReceipt("玩家", reply)).doesNotContain("格式错误", "交房源样式错误")
                .contains(accepted, "点击退码");
    }
}
