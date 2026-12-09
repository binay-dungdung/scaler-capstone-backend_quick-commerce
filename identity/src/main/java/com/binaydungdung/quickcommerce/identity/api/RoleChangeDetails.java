package com.binaydungdung.quickcommerce.identity.api;

import java.time.Instant;

/** One row of an account's role history. */
public record RoleChangeDetails(Role role, RoleChangeKind change, AccountId changedBy, Instant changedAt) {
}
