package com.binaydungdung.quickcommerce.identity.api;

import java.time.Instant;
import java.util.Set;

/** An account as other modules and admins see it. The password hash never leaves the identity module. */
public record AccountDetails(
        AccountId id,
        String email,
        String displayName,
        Set<Role> roles,
        boolean locked,
        Instant createdAt
) {

    public AccountDetails {
        roles = Set.copyOf(roles);
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }
}
