package com.binaydungdung.quickcommerce.identity.account.dtos;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.Role;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Roles are sorted by name, so the answer does not change between calls. A deleted account has no email, number or
 * roles, and deleted is true.
 */
public record AccountResponse(UUID id, String email, String displayName, String mobileNumber, List<Role> roles,
                              boolean locked, boolean deleted, Instant createdAt) {

    public static AccountResponse of(AccountDetails account) {
        return new AccountResponse(account.id().value(), account.email(), account.displayName(),
                account.mobileNumber(), account.roles().stream().sorted(Comparator.comparing(Role::name)).toList(),
                account.locked(), account.deleted(), account.createdAt());
    }
}
