package com.binaydungdung.quickcommerce.identity.api.account;

public sealed interface RoleChangeFailure {

    record AccountNotFound(AccountId accountId) implements RoleChangeFailure {
    }

    /** A platform admin cannot take PLATFORM_ADMIN from themselves, so the last admin cannot lock everyone out. */
    record CannotRevokeOwnAdminRole(AccountId accountId) implements RoleChangeFailure {
    }
}
