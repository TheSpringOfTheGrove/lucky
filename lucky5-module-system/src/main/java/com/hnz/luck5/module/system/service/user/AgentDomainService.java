package com.hnz.luck5.module.system.service.user;

import com.hnz.luck5.framework.common.enums.UserTypeEnum;
import com.hnz.luck5.framework.common.util.servlet.ServletUtils;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.system.dal.dataobject.user.AdminUserDO;
import com.hnz.luck5.module.system.dal.mysql.user.AdminUserMapper;
import com.hnz.luck5.module.system.util.user.AdminUserExpiration;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.system.enums.ErrorCodeConstants.USER_AGENT_DOMAIN_ACCESS_DENIED;
import static com.hnz.luck5.module.system.enums.ErrorCodeConstants.USER_AGENT_DOMAIN_INVALID;
import static com.hnz.luck5.module.system.enums.ErrorCodeConstants.USER_AGENT_DOMAIN_TAKEN;

@Service
@RequiredArgsConstructor
public class AgentDomainService {

    private static final String SUFFIX = ".80908.cn";
    private static final String MAIN_SITE_CODE = "453400";
    private static final Pattern CODE = Pattern.compile("[0-9]{6}");

    private final AdminUserMapper userMapper;

    public void validateBinding(String code, Long userId) {
        if (!isAgentCode(code)) {
            throw exception(USER_AGENT_DOMAIN_INVALID);
        }
        Long assignedUserId = TenantUtils.executeIgnore(() -> DataPermissionUtils.executeIgnore(
                () -> userMapper.selectAgentDomainOwnerId(code)));
        if (assignedUserId != null && !Objects.equals(assignedUserId, userId)) {
            throw exception(USER_AGENT_DOMAIN_TAKEN);
        }
    }

    public boolean canIssueCertificate(String host) {
        return activeTenantId(host) != null;
    }

    public Long activeTenantId(String host) {
        String code = domainCode(host);
        AdminUserDO agent = code == null ? null : findActiveAgent(code);
        return agent == null ? null : agent.getTenantId();
    }

    public void requireAccountAccess(Long tenantId, Long userId, Integer userType) {
        HttpServletRequest request = ServletUtils.getRequest();
        String code = request == null ? null : domainCode(request.getServerName());
        if (code == null) {
            return;
        }
        AdminUserDO boundAgent = findActiveAgent(code);
        if (boundAgent == null || !Objects.equals(userType, UserTypeEnum.ADMIN.getValue())
                || !Objects.equals(boundAgent.getId(), userId) || !Objects.equals(boundAgent.getTenantId(), tenantId)) {
            throw exception(USER_AGENT_DOMAIN_ACCESS_DENIED);
        }
    }

    private AdminUserDO findActiveAgent(String code) {
        AdminUserDO agent = TenantUtils.executeIgnore(() -> DataPermissionUtils.executeIgnore(
                () -> userMapper.selectActiveAgentByDomainCode(code)));
        return agent == null || AdminUserExpiration.isExpired(agent.getExpireTime(), LocalDateTime.now()) ? null : agent;
    }

    private static String domainCode(String host) {
        if (host == null) {
            return null;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (!normalized.endsWith(SUFFIX)) {
            return null;
        }
        String code = normalized.substring(0, normalized.length() - SUFFIX.length());
        return isAgentCode(code) ? code : null;
    }

    private static boolean isAgentCode(String code) {
        return code != null && CODE.matcher(code).matches() && !MAIN_SITE_CODE.equals(code);
    }
}
