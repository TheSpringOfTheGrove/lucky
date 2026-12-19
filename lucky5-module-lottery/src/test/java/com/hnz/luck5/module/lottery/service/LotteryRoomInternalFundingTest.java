package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.dal.dataobject.AmountRecordDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MessageDO;
import com.hnz.luck5.module.lottery.dal.mysql.AmountRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MessageMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LotteryRoomInternalFundingTest {
    private LotteryServiceImpl service;
    private MemberDO viewer;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), MessageDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AmountRecordDO.class);
        service = new LotteryServiceImpl();
        viewer = new MemberDO();
        viewer.setId("M-1");
        viewer.setUserId(7L);
        viewer.setMemberType("PLAYER");
    }

    @Test
    void groupAndPrivateMemberQueriesKeepAutomaticProxyTransfers() {
        for (String channel : new String[]{"网页群", "网页私聊"}) {
            LambdaQueryWrapper<MessageDO> query = ReflectionTestUtils.invokeMethod(service,
                    "roomMemberMessageQuery", viewer, channel);
            assertThat(query.getSqlSegment()).contains("user_id =", "channel =")
                    .doesNotContain("message_type", "command_type", "external_id");
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(7L, channel);
        }
    }

    @Test
    void groupHistoryAlsoLoadsLegacySystemChannelAutomaticProxyTransfers() {
        LambdaQueryWrapper<MessageDO> query = ReflectionTestUtils.invokeMethod(service,
                "legacyAutoProxyTransferQuery", 7L, 123L);
        assertThat(query.getSqlSegment()).contains("user_id =", "channel =", "message_type =",
                "command_type IN", "id <", "LIMIT 100");
        assertThat(query.getParamNameValuePairs().values()).contains(7L, "系统", "AUTO_PROXY",
                "DEPOSIT_REQUEST", "WITHDRAW_REQUEST", 123L);
    }

    @Test
    void amountQueryIsOwnMemberScopedAndExcludesBothStableAndLegacyInternalSources() {
        LambdaQueryWrapper<AmountRecordDO> query = ReflectionTestUtils.invokeMethod(service,
                "roomAmountRecordQuery", viewer);
        assertThat(query.getSqlSegment()).contains("user_id =", "member_id =", "record_source IS NULL",
                "record_source NOT IN", "remark IS NULL", "remark NOT LIKE", "LIMIT 20");
        assertThat(query.getParamNameValuePairs().values()).contains(7L, "M-1", "AUTO_PROXY", "ADMIN",
                "%自动托虚拟积分不足%", "%自动托上下分自动审核%", "%后台即时操作%", "%后台手动操作%");
    }

    @Test
    void automaticProxyTopUpUsesAdministrativeReceiptWithoutAPlayerCommand() {
        MemberMapper memberMapper = mock(MemberMapper.class);
        AmountRecordMapper amountRecordMapper = mock(AmountRecordMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        LotteryBalanceLedgerService ledgerService = mock(LotteryBalanceLedgerService.class);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(service, "amountRecordMapper", amountRecordMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "balanceLedgerService", ledgerService);
        ReflectionTestUtils.setField(service, "robotReplyTemplate", new LotteryRobotReplyTemplate());

        MemberDO proxy = new MemberDO();
        proxy.setId("M-1");
        proxy.setUserId(7L);
        proxy.setName("阿青");
        proxy.setMemberType("AUTO_PROXY");
        proxy.setAutoProxy(true);
        proxy.setAutoBetEnabled(true);
        proxy.setBalance(new BigDecimal("148.00"));
        when(memberMapper.selectOne(any())).thenReturn(proxy);
        when(messageMapper.selectOne(any())).thenReturn(null);
        when(ledgerService.change(any(), any(), any(), any(), any(), any()))
                .thenReturn(new LotteryBalanceLedgerService.BalanceChange(
                        new BigDecimal("148.00"), new BigDecimal("1148.00")));

        service.autoTopUpProxy(7L, "M-1", "20261220001", new BigDecimal("1000.00"));

        ArgumentCaptor<MessageDO> messageCaptor = ArgumentCaptor.forClass(MessageDO.class);
        verify(messageMapper).insert(messageCaptor.capture());
        assertThat(messageCaptor.getValue().getContent()).isEmpty();
        assertThat(messageCaptor.getValue().getReply()).isEqualTo("@阿青\n加油：1000\n现在:1148.00");
    }
}
