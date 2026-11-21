package com.binaydungdung.quickcommerce.identity.repository;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Session;

import java.time.Instant;

public interface SessionRepository {

    Session save(Session session);

    boolean isActive(SessionId id);

    void updateLastUsedAt(SessionId id, Instant lastUsedAt);

    /** Revokes the session only if it belongs to the account and is still active. */
    boolean revoke(SessionId id, AccountId accountId, Instant revokedAt);

    int revokeAllForAccount(AccountId accountId, Instant revokedAt);
}