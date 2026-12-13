package com.binaydungdung.quickcommerce.identity.api.account;

import java.time.Instant;
import java.util.Set;

/**
 * An account as other modules and admins see it. The password hash never leaves the identity module. The mobile
 * number is null until the account verifies one. The email is null for an account signed up with a mobile number
 * alone. A deleted account has neither, no roles, and the display name "Deleted account".
 */
public record AccountDetails(
        AccountId id,
        String email,
        String displayName,
        String mobileNumber,
        Set<Role> roles,
        boolean locked,
        boolean deleted,
        Instant createdAt
) {

    public AccountDetails {
        roles = Set.copyOf(roles);
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }
}
