package com.hnz.luck5.module.system.service.deletion;

/** Synchronous module extension used to veto destructive system account or tenant deletion. */
public interface BusinessDeletionGuard {

    default void beforeDeleteUser(Long tenantId, Long userId) {
    }

    default void beforeDeleteTenant(Long tenantId) {
    }
}
