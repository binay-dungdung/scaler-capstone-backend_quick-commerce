package com.binaydungdung.quickcommerce.identity.otp.models;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A code sent by SMS to prove that someone has the phone with a number. Only a keyed hash of the code is stored (see
 * OtpHasher), because a six digit code has only a million values and a plain hash of one is found in a second. A code
 * works once, before it expires, and stops working after too many wrong tries.
 */
@Entity
@Table(schema = "identity", name = "otp_codes")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OtpCode extends NewEntityTracking {

    @Id
    private UUID id;

    /** Null for a LOGIN code, which belongs to the number. */
    @Column(name = "account_id", updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private OtpPurpose purpose;

    @Column(name = "mobile_number", nullable = false, updatable = false, length = 16)
    private String mobileNumber;

    @Column(name = "code_hash", nullable = false, updatable = false, length = 64)
    private String codeHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "wrong_tries", nullable = false)
    private int wrongTries;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 20)
    private OtpEndReason endReason;

    private OtpCode(UUID id, UUID accountId, OtpPurpose purpose, MobileNumber mobileNumber, String codeHash,
                    Instant createdAt, Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.purpose = Objects.requireNonNull(purpose, "purpose must not be null");
        if (purpose.belongsToAccount() != (accountId != null)) {
            throw new IllegalArgumentException(purpose + " code must " + (purpose.belongsToAccount() ? "" : "not ")
                    + "have an account");
        }
        this.accountId = accountId;
        this.mobileNumber = Objects.requireNonNull(mobileNumber, "mobileNumber must not be null").value();
        this.codeHash = Objects.requireNonNull(codeHash, "codeHash must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
    }

    /** The hash is made from the id, so the caller picks the id first and passes it in. */
    public static OtpCode forLogin(UUID id, MobileNumber mobileNumber, String codeHash, Instant now,
                                   Instant expiresAt) {
        return new OtpCode(id, null, OtpPurpose.LOGIN, mobileNumber, codeHash, now, expiresAt);
    }

    public static OtpCode forAddingNumber(UUID id, UUID accountId, MobileNumber mobileNumber, String codeHash,
                                          Instant now, Instant expiresAt) {
        return new OtpCode(id, Objects.requireNonNull(accountId, "accountId must not be null"),
                OtpPurpose.ADD_MOBILE_NUMBER, mobileNumber, codeHash, now, expiresAt);
    }

    public boolean canBeUsed(Instant now) {
        return endedAt == null && expiresAt.isAfter(now);
    }

    public boolean isFor(MobileNumber number) {
        return mobileNumber.equals(number.value());
    }

    /** Counts a wrong code. Returns true when this try used up the last one and the code stopped working. */
    public boolean countWrongTry(int maxWrongTries, Instant now) {
        wrongTries++;
        if (wrongTries >= maxWrongTries) {
            end(OtpEndReason.TOO_MANY_TRIES, now);
            return true;
        }
        return false;
    }

    public void markUsed(Instant now) {
        end(OtpEndReason.USED, now);
    }

    private void end(OtpEndReason reason, Instant now) {
        if (endedAt != null) {
            throw new IllegalStateException("code " + id + " has already ended");
        }
        this.endedAt = Objects.requireNonNull(now, "now must not be null");
        this.endReason = reason;
    }
}
