package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OrderDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SystemStateDO;
import com.hnz.luck5.module.lottery.dal.mysql.AmountRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.AutoProxyExecutionMapper;
import com.hnz.luck5.module.lottery.dal.mysql.IssueMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OrderMapper;
import com.hnz.luck5.module.lottery.dal.mysql.PlayerFollowExecutionMapper;
import com.hnz.luck5.module.lottery.dal.mysql.PlayerFollowMapper;
import com.hnz.luck5.module.lottery.dal.mysql.RebateRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SystemStateMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotteryMemberDeletionGuardTest {

    @Mock private MemberMapper memberMapper;
    @Mock private SystemStateMapper systemStateMapper;
    @Mock private IssueMapper issueMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private AmountRecordMapper amountRecordMapper;
    @Mock private RebateRecordMapper rebateRecordMapper;
    @Mock private PlayerFollowMapper playerFollowMapper;
    @Mock private PlayerFollowExecutionMapper playerFollowExecutionMapper;
    @Mock private AutoProxyExecutionMapper autoProxyExecutionMapper;
    @InjectMocks private LotteryMemberDeletionGuard guard;

    @Test
    void blocksMemberWithUnsettledOrders() {
        MemberDO member = member();
        OrderDO unresolved = new OrderDO();
        unresolved.setId("order-1");
        unresolved.setStatus("未开奖");
        when(memberMapper.selectOne(any())).thenReturn(member);
        when(systemStateMapper.selectOne(any())).thenReturn(null);
        when(orderMapper.selectList(any())).thenReturn(List.of(unresolved));
        when(orderMapper.selectCount(any())).thenReturn(0L);
        when(amountRecordMapper.selectCount(any())).thenReturn(0L);
        when(autoProxyExecutionMapper.selectCount(any())).thenReturn(0L);

        LotteryMemberDeletionGuard.DeletionCheck result = guard.check(7L, member.getId(), true);

        assertThat(result.allowed()).isFalse();
        assertThat(result.unsettledOrders()).isEqualTo(1);
        assertThat(result.reasons()).anyMatch(reason -> reason.contains("尚未结算"));
    }

    @Test
    void allowsMemberAfterAllFinancialAndOperationalStateIsClear() {
        MemberDO member = member();
        when(memberMapper.selectOne(any())).thenReturn(member);
        when(systemStateMapper.selectOne(any())).thenReturn(null);
        when(orderMapper.selectList(any())).thenReturn(List.of());
        when(orderMapper.selectCount(any())).thenReturn(0L);
        when(amountRecordMapper.selectCount(any())).thenReturn(0L);
        when(autoProxyExecutionMapper.selectCount(any())).thenReturn(0L);

        LotteryMemberDeletionGuard.DeletionCheck result = guard.check(7L, member.getId(), false);

        assertThat(result.allowed()).isTrue();
        assertThat(result.reasons()).isEmpty();
    }

    @Test
    void allowsMemberWhenRoomIsClosedWithoutConsultingMarketIssue() {
        MemberDO member = member();
        SystemStateDO state = new SystemStateDO();
        state.setRoomOpen(false);
        when(memberMapper.selectOne(any())).thenReturn(member);
        when(systemStateMapper.selectOne(any())).thenReturn(state);
        when(orderMapper.selectList(any())).thenReturn(List.of());
        when(orderMapper.selectCount(any())).thenReturn(0L);
        when(amountRecordMapper.selectCount(any())).thenReturn(0L);
        when(autoProxyExecutionMapper.selectCount(any())).thenReturn(0L);

        LotteryMemberDeletionGuard.DeletionCheck result = guard.check(7L, member.getId(), false);

        assertThat(result.allowed()).isTrue();
        assertThat(result.roomOpen()).isFalse();
        assertThat(result.reasons()).doesNotContain("当前正在开盘，请先关闭房间");
        verifyNoInteractions(issueMapper);
    }

    @Test
    void blocksMemberWhenOwnerRoomIsOpen() {
        MemberDO member = member();
        SystemStateDO state = new SystemStateDO();
        state.setRoomOpen(true);
        when(memberMapper.selectOne(any())).thenReturn(member);
        when(systemStateMapper.selectOne(any())).thenReturn(state);
        when(orderMapper.selectList(any())).thenReturn(List.of());
        when(orderMapper.selectCount(any())).thenReturn(0L);
        when(amountRecordMapper.selectCount(any())).thenReturn(0L);
        when(autoProxyExecutionMapper.selectCount(any())).thenReturn(0L);

        LotteryMemberDeletionGuard.DeletionCheck result = guard.check(7L, member.getId(), false);

        assertThat(result.allowed()).isFalse();
        assertThat(result.roomOpen()).isTrue();
        assertThat(result.reasons()).contains("当前正在开盘，请先关闭房间");
        verifyNoInteractions(issueMapper);
    }

    private MemberDO member() {
        MemberDO member = new MemberDO();
        member.setId("member-1");
        member.setUserId(7L);
        member.setName("玩家甲");
        member.setBalance(BigDecimal.ZERO);
        member.setNormalRate(BigDecimal.ZERO);
        member.setLhhRate(BigDecimal.ZERO);
        member.setPartnerNormalRate(BigDecimal.ZERO);
        member.setPartnerLhhRate(BigDecimal.ZERO);
        member.setMemberType("REAL");
        member.setAutoProxy(false);
        member.setTag("会员");
        return member;
    }
}
