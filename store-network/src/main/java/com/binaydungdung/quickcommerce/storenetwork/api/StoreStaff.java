package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Objects;
import java.util.UUID;

/**
 * The person calling a store endpoint. A platform admin runs every store; anyone else runs the stores they are
 * assigned to.
 */
public record StoreStaff(AccountId accountId, boolean platformAdmin) {

    public StoreStaff {
        Objects.requireNonNull(accountId, "accountId must not be null");
    }

    /**
     * Reads the caller from the request: the access token's subject is the account id, and its roles are the request's
     * roles. The server's security rules have already let only store operators and platform admins through.
     */
    public static StoreStaff of(HttpServletRequest request) {
        return new StoreStaff(new AccountId(UUID.fromString(request.getUserPrincipal().getName())),
                request.isUserInRole(Role.PLATFORM_ADMIN.name()));
    }
}
