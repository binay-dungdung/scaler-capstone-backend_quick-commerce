package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.SessionId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public final class RefreshTokenRecord {

    private final UUID id;
    private final AccountId accountId;
    private final SessionId sessionId;
    private final String tokenHash;
    private final Instant issuedAt;
    private final Instant expiresAt;
    private boolean revoked;
    private UUID replacedByTokenId;

    private RefreshTokenRecord(UUID id, AccountId accountId, SessionId sessionId, String tokenHash,
                               Instant issuedAt, Instant expiresAt, boolean revoked, UUID replacedByTokenId) {
        this.id = id;
        this.accountId = accountId;
        this.sessionId = sessionId;
        this.tokenHash = tokenHash;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.revoked = revoked;
        this.replacedByTokenId = replacedByTokenId;
    }

    public static RefreshTokenRecord issue(AccountId accountId, SessionId sessionId, String tokenHash,
                                           Instant issuedAt, Instant expiresAt) {
        return new RefreshTokenRecord(UUID.randomUUID(), accountId, sessionId,
                tokenHash, issuedAt, expiresAt, false, null);
    }

    public static RefreshTokenRecord rotateFrom(RefreshTokenRecord previous, String newTokenHash,
                                                Instant issuedAt, Instant expiresAt) {
        return new RefreshTokenRecord(UUID.randomUUID(), previous.accountId, previous.sessionId,
                newTokenHash, issuedAt, expiresAt, false, null);
    }

    public static RefreshTokenRecord reconstitute(UUID id, AccountId accountId, SessionId sessionId, String tokenHash,
                                                  Instant issuedAt, Instant expiresAt, boolean revoked,
                                                  UUID replacedByTokenId) {
        return new RefreshTokenRecord(id, accountId, sessionId, tokenHash, issuedAt, expiresAt, revoked, replacedByTokenId);
    }

    public void markReplacedBy(UUID newTokenId) {
        this.replacedByTokenId = Objects.requireNonNull(newTokenId, "newTokenId must not be null");
        this.revoked = true;
    }

    public void revoke() {
        this.revoked = true;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public UUID id() {
        return id;
    }

    public AccountId accountId() {
        return accountId;
    }

    public SessionId sessionId() {
        return sessionId;
    }

    public String tokenHash() {
        return tokenHash;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public UUID replacedByTokenId() {
        return replacedByTokenId;
    }
}