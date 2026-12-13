package com.binaydungdung.quickcommerce.shared.audit;

import java.util.Objects;
import java.util.UUID;

/**
 * Who did it: a signed-in account, or the app itself, such as a job or a payment gateway's webhook. accountId is
 * null for the app. Only the id is kept, never a name or an email, so a deleted account leaves nothing personal
 * behind in the audit log.
 */
public record AuditActor(Type type, UUID accountId) {

    public enum Type {
        ACCOUNT,
        SYSTEM
    }

    public AuditActor {
        Objects.requireNonNull(type, "type must not be null");
        if ((type == Type.ACCOUNT) != (accountId != null)) {
            throw new IllegalArgumentException("an ACCOUNT actor has an account id, and only an ACCOUNT actor does");
        }
    }

    public static AuditActor account(UUID accountId) {
        return new AuditActor(Type.ACCOUNT, Objects.requireNonNull(accountId, "accountId must not be null"));
    }

    public static AuditActor system() {
        return new AuditActor(Type.SYSTEM, null);
    }
}
