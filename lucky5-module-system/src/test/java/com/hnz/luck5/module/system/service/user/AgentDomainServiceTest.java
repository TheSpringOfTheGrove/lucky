package com.hnz.luck5.module.system.service.user;

import com.hnz.luck5.framework.common.enums.UserTypeEnum;
import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.module.system.dal.dataobject.user.AdminUserDO;
import com.hnz.luck5.module.system.dal.mysql.user.AdminUserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

import static com.hnz.luck5.module.system.enums.ErrorCodeConstants.USER_AGENT_DOMAIN_ACCESS_DENIED;
import static com.hnz.luck5.module.system.enums.ErrorCodeConstants.USER_AGENT_DOMAIN_TAKEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentDomainServiceTest {

    private final AdminUserMapper userMapper = mock(AdminUserMapper.class);
    private final AgentDomainService service = new AgentDomainService(userMapper);

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void approvesCertificatesOnlyForBoundActiveAgents() {
        when(userMapper.selectActiveAgentByDomainCode("456789"))
                .thenReturn(agent(LocalDateTime.now().plusDays(1)));
        when(userMapper.selectActiveAgentByDomainCode("123456"))
                .thenReturn(agent(LocalDateTime.now().minusDays(1)));

        assertThat(service.canIssueCertificate("456789.80908.cn")).isTrue();
        assertThat(service.canIssueCertificate("123456.80908.cn")).isFalse();
        assertThat(service.canIssueCertificate("345678.80908.cn")).isFalse();
        assertThat(service.canIssueCertificate("453400.80908.cn")).isFalse();
        assertThat(service.canIssueCertificate("456789.80908.cn.example.com")).isFalse();
        assertThat(service.activeTenantId("456789.80908.cn")).isEqualTo(15L);
    }

    @Test
    void onlyBoundAccountCanUseTheAgentHost() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName("456789.80908.cn");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(userMapper.selectActiveAgentByDomainCode("456789"))
                .thenReturn(agent(LocalDateTime.now().plusDays(1)));

        service.requireAccountAccess(15L, 9L, UserTypeEnum.ADMIN.getValue());
        assertThatThrownBy(() -> service.requireAccountAccess(15L, 10L, UserTypeEnum.ADMIN.getValue()))
                .isInstanceOfSatisfying(ServiceException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(USER_AGENT_DOMAIN_ACCESS_DENIED.getCode()));
        assertThatThrownBy(() -> service.requireAccountAccess(1L, 9L, UserTypeEnum.ADMIN.getValue()))
                .isInstanceOf(ServiceException.class);
    }

    @Test
    void mainSiteUsesExistingAuthenticationRules() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName("453400.80908.cn");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        service.requireAccountAccess(1L, 1L, UserTypeEnum.ADMIN.getValue());
        verifyNoInteractions(userMapper);
    }

    @Test
    void assignedCodesAreGloballyUnique() {
        when(userMapper.selectAgentDomainOwnerId("456789")).thenReturn(9L);

        assertThatThrownBy(() -> service.validateBinding("456789", 10L))
                .isInstanceOfSatisfying(ServiceException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(USER_AGENT_DOMAIN_TAKEN.getCode()));
        service.validateBinding("456789", 9L);
    }

    private AdminUserDO agent(LocalDateTime expiresAt) {
        AdminUserDO agent = new AdminUserDO();
        agent.setId(9L);
        agent.setTenantId(15L);
        agent.setExpireTime(expiresAt);
        return agent;
    }
}
