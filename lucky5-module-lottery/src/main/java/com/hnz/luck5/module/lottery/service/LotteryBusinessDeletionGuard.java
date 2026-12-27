package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.system.service.deletion.BusinessDeletionGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.LOTTERY_OWNER_DELETE_BLOCKED;

@Component
@RequiredArgsConstructor
public class LotteryBusinessDeletionGuard implements BusinessDeletionGuard {

    private final LotteryMemberDeletionGuard memberDeletionGuard;
    private final LotteryOwnerDeletionService ownerDeletionService;

    @Override
    public void beforeDeleteOwner(Long tenantId, Long userId) {
        ownerDeletionService.deleteOwnerData(tenantId, userId);
    }

    @Override
    public void beforeDeleteUser(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) return;
        TenantUtils.execute(tenantId, () -> {
            LotteryMemberDeletionGuard.OwnerDeletionCheck check = memberDeletionGuard.checkOwner(userId);
            if (!check.allowed()) throw exception(LOTTERY_OWNER_DELETE_BLOCKED, String.join("；", check.reasons()));
        });
    }

    @Override
    public void beforeDeleteTenant(Long tenantId) {
        if (tenantId == null) return;
        TenantUtils.execute(tenantId, () -> {
            LotteryMemberDeletionGuard.TenantDeletionCheck check = memberDeletionGuard.checkTenant();
            if (!check.allowed()) throw exception(LOTTERY_OWNER_DELETE_BLOCKED, String.join("；", check.reasons()));
        });
    }
}
