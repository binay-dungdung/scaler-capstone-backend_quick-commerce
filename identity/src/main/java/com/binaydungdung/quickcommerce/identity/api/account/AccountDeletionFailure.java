package com.binaydungdung.quickcommerce.identity.api.account;

import java.time.Duration;

public sealed interface AccountDeletionFailure {

    record AccountNotFound(AccountId accountId) implements AccountDeletionFailure {
    }

    /** Deleting your own account needs a login within loginWithin, so a stolen long-lived session cannot do it. */
    record RecentLoginRequired(Duration loginWithin) implements AccountDeletionFailure {
    }

    /** A platform admin's role must be taken away by another platform admin first. */
    record PlatformAdmin(AccountId accountId) implements AccountDeletionFailure {
    }

    record Blocked(AccountDeletionBlocker blocker) implements AccountDeletionFailure {
    }
}
