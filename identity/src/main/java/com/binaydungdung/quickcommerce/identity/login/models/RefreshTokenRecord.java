package com.binaydungdung.quickcommerce.identity.login.models;

import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(schema = "identity", name = "refresh_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshTokenRecord extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private boolean revoked;

    @Column(name = "replaced_by_token_id")
    private UUID replacedByTokenId;

    private RefreshTokenRecord(UUID accountId, UUID sessionId, String tokenHash, Instant issuedAt, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    public static RefreshTokenRecord issue(UUID accountId, UUID sessionId, String tokenHash,
                                           Instant issuedAt, Instant expiresAt) {
        return new RefreshTokenRecord(accountId, sessionId, tokenHash, issuedAt, expiresAt);
    }

    public static RefreshTokenRecord rotateFrom(RefreshTokenRecord previous, String newTokenHash,
                                                Instant issuedAt, Instant expiresAt) {
        return new RefreshTokenRecord(previous.accountId, previous.sessionId, newTokenHash, issuedAt, expiresAt);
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
}