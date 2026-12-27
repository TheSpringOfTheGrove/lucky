package com.hnz.luck5.module.system.service.deletion;

/** Synchronous module extension for account and tenant deletion. */
public interface BusinessDeletionGuard {

    default void beforeDeleteUser(Long tenantId, Long userId) {
    }

    default void beforeDeleteOwner(Long tenantId, Long userId) {
        beforeDeleteUser(tenantId, userId);
    }

    default void beforeDeleteTenant(Long tenantId) {
    }
}
