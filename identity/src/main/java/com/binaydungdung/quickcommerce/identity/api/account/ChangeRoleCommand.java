package com.binaydungdung.quickcommerce.identity.api.account;

import java.util.Objects;

/** Gives a role to an account or takes it away. changedBy is the platform admin asking, kept in the history. */
public record ChangeRoleCommand(AccountId accountId, Role role, AccountId changedBy) {

    public ChangeRoleCommand {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(changedBy, "changedBy must not be null");
    }
}
