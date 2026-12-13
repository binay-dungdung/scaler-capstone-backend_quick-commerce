package com.binaydungdung.quickcommerce.identity.registration.models;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHashConverter;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A registration waiting for its email to be confirmed. It holds what the person typed at register (the password
 * only as its hash) and the SHA-256 hash of the token in the emailed link, so a copy of the table cannot be used to
 * confirm anyone's email. The account is created from it only when the link is opened, before the link expires.
 */
@Entity
@Table(schema = "identity", name = "pending_registrations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PendingRegistration extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false, length = Account.MAX_EMAIL_LENGTH)
    private String email;

    @Convert(converter = PasswordHashConverter.class)
    @Column(name = "password_hash", nullable = false, updatable = false, length = 100)
    private PasswordHash passwordHash;

    @Column(name = "display_name", nullable = false, updatable = false, length = Account.MAX_DISPLAY_NAME_LENGTH)
    private String displayName;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    private PendingRegistration(UUID id, String email, PasswordHash passwordHash, String displayName,
                                String tokenHash, Instant createdAt, Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = Account.normaliseEmail(email);
        if (this.email.length() > Account.MAX_EMAIL_LENGTH) {
            throw new IllegalArgumentException("email must be at most " + Account.MAX_EMAIL_LENGTH + " characters");
        }
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash must not be null");
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        this.displayName = displayName.trim();
        if (this.displayName.length() > Account.MAX_DISPLAY_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "displayName must be at most " + Account.MAX_DISPLAY_NAME_LENGTH + " characters");
        }
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
    }

    public static PendingRegistration create(String email, PasswordHash passwordHash, String displayName,
                                             String tokenHash, Instant now, Instant expiresAt) {
        return new PendingRegistration(UUID.randomUUID(), email, passwordHash, displayName, tokenHash, now, expiresAt);
    }
}