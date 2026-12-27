package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.hnz.luck5.framework.security.core.LoginUser;
import com.hnz.luck5.module.lottery.dal.dataobject.AmountRecordDO;
import com.hnz.luck5.module.lottery.dal.dataobject.ChimaRecordDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SystemStateDO;
import com.hnz.luck5.module.lottery.dal.mysql.AmountRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.ChimaRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MessageMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OperationLogMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SystemStateMapper;
import com.hnz.luck5.module.system.dal.dataobject.user.AdminUserDO;
import com.hnz.luck5.module.system.service.user.AdminUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotteryManualMemberMaintenanceTest {

    @Mock private MemberMapper memberMapper;
    @Mock private SystemStateMapper systemStateMapper;
    @Mock private ChimaRecordMapper chimaRecordMapper;
    @Mock private AmountRecordMapper amountRecordMapper;
    @Mock private MessageMapper messageMapper;
    @Mock private OperationLogMapper operationLogMapper;
    @Mock private AdminUserService adminUserService;
    @Mock private LotteryMemberDeletionGuard memberDeletionGuard;
    @InjectMocks private LotteryServiceImpl service;

    private final SystemStateDO openState = new SystemStateDO();
    private final MemberDO member = new MemberDO();

    @BeforeEach
    void setUp() {
        LoginUser user = new LoginUser();
        user.setId(7L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        openState.setUserId(7L);
        openState.setRoomOpen(true);
        member.setUserId(7L);
        member.setId("member-1");
        member.setName("player");
        member.setBalance(new BigDecimal("120.00"));
        member.setTotalBet(new BigDecimal("50.00"));
        member.setProfitLoss(new BigDecimal("20.00"));
        member.setVersion(3);
    }

    @AfterEach
    void clearLogin() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void toolbarClearResetsFlowAndChimaWhileTheRoomIsOpen() {
        AdminUserDO admin = new AdminUserDO();
        admin.setPassword("stored-password-hash");
        when(adminUserService.getUser(7L)).thenReturn(admin);
        when(adminUserService.isPasswordMatch("test-password", admin.getPassword())).thenReturn(true);
        when(systemStateMapper.selectOne(any())).thenReturn(openState);
        when(memberMapper.selectList(any())).thenReturn(List.of(member));
        ChimaRecordDO chima = new ChimaRecordDO();
        chima.setFakeAmount(BigDecimal.TEN);
        chima.setTotalWin(BigDecimal.ONE);
        when(chimaRecordMapper.selectList(any())).thenReturn(List.of(chima));

        assertThat(service.clearAllMemberFlows("test-password")).isEqualTo(1);

        assertResetMember();
        assertThat(openState.getChimaClearedAt()).isEqualTo(member.getFlowClearedAt());
        assertThat(chima.getFakeAmount()).isZero();
        assertThat(chima.getTotalWin()).isZero();
        verifyNoInteractions(memberDeletionGuard);
    }

    @Test
    void toolbarClearStillRequiresTheCurrentPassword() {
        assertThatThrownBy(() -> service.clearAllMemberFlows("invalid")).hasMessageContaining("密码");
        verifyNoInteractions(memberMapper, systemStateMapper, chimaRecordMapper, memberDeletionGuard);
    }

    @Test
    void clearsOneMemberWhileTheRoomIsOpen() {
        mockLockedMember();

        service.clearMember(member.getId());

        assertResetMember();
        verifyNoInteractions(memberDeletionGuard, chimaRecordMapper);
    }

    @Test
    void deletesAnActiveMemberAndClosesPendingAmountRequests() {
        mockLockedMember();
        AmountRecordDO pending = new AmountRecordDO();
        pending.setId("request-1");
        pending.setType("上分");
        pending.setStatus("待审核");
        pending.setUserId(7L);
        pending.setMemberName(member.getName());
        when(amountRecordMapper.selectList(any())).thenReturn(List.of(pending));
        when(amountRecordMapper.update(eq(pending), any(LambdaUpdateWrapper.class))).thenReturn(1);

        service.deleteMember(member.getId());

        verify(memberDeletionGuard).stopDependentTasks(7L, member);
        verify(memberMapper).deleteById(member.getId());
        assertThat(pending.getStatus()).isEqualTo("已拒绝");
        assertThat(pending.getAuditedAt()).isNotNull();
        assertThat(member.getBalance()).isEqualByComparingTo("120.00");
    }

    private void mockLockedMember() {
        when(systemStateMapper.selectOne(any())).thenReturn(openState);
        when(memberMapper.selectById(member.getId())).thenReturn(member);
        when(memberMapper.selectOne(any())).thenReturn(member);
    }

    private void assertResetMember() {
        verify(memberMapper).updateById(member);
        assertThat(member.getBalance()).isEqualByComparingTo("120.00");
        assertThat(member.getTotalBet()).isZero();
        assertThat(member.getProfitLoss()).isZero();
        assertThat(member.getFlowClearedAt()).isNotNull();
        assertThat(member.getVersion()).isEqualTo(4);
    }
}
