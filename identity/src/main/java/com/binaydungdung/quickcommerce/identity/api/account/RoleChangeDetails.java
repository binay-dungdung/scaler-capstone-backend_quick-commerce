package com.binaydungdung.quickcommerce.identity.api.account;

import java.time.Instant;

/** One row of an account's role history. */
public record RoleChangeDetails(Role role, RoleChangeKind change, AccountId changedBy, Instant changedAt) {
}
