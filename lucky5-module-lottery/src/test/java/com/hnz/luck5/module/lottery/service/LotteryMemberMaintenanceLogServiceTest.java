package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.security.core.LoginUser;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OperationLogDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SystemStateDO;
import com.hnz.luck5.module.lottery.dal.mysql.AmountRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OperationLogMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SystemStateMapper;
import com.hnz.luck5.module.system.dal.dataobject.user.AdminUserDO;
import com.hnz.luck5.module.system.service.user.AdminUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotteryMemberMaintenanceLogServiceTest {

    @Mock private AdminUserService adminUserService;
    @Mock private MemberMapper memberMapper;
    @Mock private SystemStateMapper systemStateMapper;
    @Mock private OperationLogMapper operationLogMapper;
    @Mock private AmountRecordMapper amountRecordMapper;
    @Mock private LotteryMemberDeletionGuard memberDeletionGuard;
    private LotteryServiceImpl service;
    private MemberDO member;

    @BeforeEach
    void setUp() {
        LoginUser operator = new LoginUser();
        operator.setId(7L);
        operator.setInfo(Map.of(LoginUser.INFO_KEY_NICKNAME, "老板"));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(operator, null));

        AdminUserDO admin = new AdminUserDO();
        admin.setPassword("test-hash");
        when(adminUserService.getUser(7L)).thenReturn(admin);
        when(adminUserService.isPasswordMatch("test-password", "test-hash")).thenReturn(true);
        when(systemStateMapper.selectOne(any())).thenReturn(new SystemStateDO());

        member = new MemberDO();
        member.setUserId(7L);
        member.setId("M-1");
        member.setName("玩家一");
        member.setBalance(new BigDecimal("13836.60"));
        member.setTotalBet(new BigDecimal("650.80"));
        member.setProfitLoss(new BigDecimal("-12.34"));
        when(memberMapper.selectById(member.getId())).thenReturn(member);
        when(memberMapper.selectOne(any())).thenReturn(member);

        service = new LotteryServiceImpl();
        ReflectionTestUtils.setField(service, "adminUserService", adminUserService);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(service, "systemStateMapper", systemStateMapper);
        ReflectionTestUtils.setField(service, "amountRecordMapper", amountRecordMapper);
        ReflectionTestUtils.setField(service, "memberDeletionGuard", memberDeletionGuard);
        ReflectionTestUtils.setField(service, "memberMaintenanceLogService",
                new LotteryMemberMaintenanceLogService(operationLogMapper));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void singleClearRecordsStatisticsBeforeReset() {
        service.clearMember(member.getId(), "test-password");

        assertThat(member.getTotalBet()).isZero();
        assertThat(member.getProfitLoss()).isZero();
        assertRecorded("清操作");
    }

    @Test
    void deletionRecordsTheRemovedMembersStatistics() {
        when(amountRecordMapper.selectList(any())).thenReturn(List.of());
        when(memberMapper.selectList(any())).thenReturn(List.of());

        service.deleteMember(member.getId(), "test-password");

        verify(memberMapper).deleteById(member.getId());
        assertRecorded("删除操作");
    }

    private void assertRecorded(String operation) {
        ArgumentCaptor<OperationLogDO> log = ArgumentCaptor.forClass(OperationLogDO.class);
        verify(operationLogMapper).insert(log.capture());
        assertThat(log.getValue()).satisfies(entry -> {
            assertThat(entry.getUserId()).isEqualTo(7L);
            assertThat(entry.getOperator()).isEqualTo("老板");
            assertThat(entry.getMember()).isEqualTo("玩家一");
            assertThat(entry.getAction()).isEqualTo(operation + "，余分：13836.60，投分：650.80，盈亏：-12.34");
        });
    }
}
