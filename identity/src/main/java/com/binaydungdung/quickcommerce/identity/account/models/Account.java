package com.binaydungdung.quickcommerce.identity.account.models;

import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHashConverter;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(schema = "identity", name = "accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Account extends NewEntityTracking {

    public static final int MAX_EMAIL_LENGTH = 254;
    public static final int MAX_DISPLAY_NAME_LENGTH = 100;
    public static final String DELETED_DISPLAY_NAME = "Deleted account";

    @Id
    private UUID id;

    /** Null, like the password, for an account signed up with a mobile number alone. */
    @Column(length = MAX_EMAIL_LENGTH)
    private String email;

    @Convert(converter = PasswordHashConverter.class)
    @Column(name = "password_hash", length = 100)
    private PasswordHash passwordHash;

    @Column(name = "display_name", nullable = false, length = MAX_DISPLAY_NAME_LENGTH)
    private String displayName;

    @Getter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "identity", name = "account_roles", joinColumns = @JoinColumn(name = "account_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 40)
    private Set<Role> roles = new HashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    @Column(name = "mobile_number", length = 16)
    private String mobileNumber;

    @Column(name = "mobile_number_verified_at")
    private Instant mobileNumberVerifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    private Account(UUID id, String email, PasswordHash passwordHash, String displayName,
                    Set<Role> roles, AccountStatus status, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = email == null ? null : requireMaxLength(normaliseEmail(email), MAX_EMAIL_LENGTH, "email");
        this.passwordHash = passwordHash;
        if ((this.email == null) != (passwordHash == null)) {
            throw new IllegalArgumentException("email and passwordHash must both be set or both be null");
        }
        this.displayName = requireMaxLength(requireNonBlank(displayName, "displayName").trim(),
                MAX_DISPLAY_NAME_LENGTH, "displayName");
        this.roles = new HashSet<>(roles);
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static Account register(String email, PasswordHash passwordHash, String displayName, Instant now) {
        return new Account(UUID.randomUUID(), email, passwordHash, displayName,
                EnumSet.of(Role.CUSTOMER), AccountStatus.ACTIVE, now);
    }

    /** An account with no email and no password: the number, verified by the caller, is the only way to log in. */
    public static Account signUpWithMobileNumber(MobileNumber number, String displayName, Instant now) {
        Account account = new Account(UUID.randomUUID(), null, null, displayName,
                EnumSet.of(Role.CUSTOMER), AccountStatus.ACTIVE, now);
        account.setVerifiedMobileNumber(number, now);
        return account;
    }

    public static String normaliseEmail(String email) {
        return requireNonBlank(email, "email").trim().toLowerCase(Locale.ROOT);
    }

    public void changePassword(PasswordHash newHash) {
        if (email == null) {
            throw new IllegalStateException("account " + id + " has no email, so it has no password");
        }
        this.passwordHash = Objects.requireNonNull(newHash, "newHash must not be null");
    }

    public void lock() {
        this.status = AccountStatus.LOCKED;
    }

    public void unlock() {
        this.status = AccountStatus.ACTIVE;
    }

    /** The caller has checked a code sent to the number, so the number is verified as of now. */
    public void setVerifiedMobileNumber(MobileNumber number, Instant now) {
        this.mobileNumber = Objects.requireNonNull(number, "number must not be null").value();
        this.mobileNumberVerifiedAt = Objects.requireNonNull(now, "now must not be null");
    }

    /** Returns false when the account has no number. Throws when the number is the only way to log in. */
    public boolean removeMobileNumber() {
        if (mobileNumber == null) {
            return false;
        }
        if (!hasEmail()) {
            throw new IllegalStateException("account " + id + " has no email, so it cannot lose its number");
        }
        this.mobileNumber = null;
        this.mobileNumberVerifiedAt = null;
        return true;
    }

    public boolean hasEmail() {
        return email != null;
    }

    public boolean hasMobileNumber(MobileNumber number) {
        return number.value().equals(mobileNumber);
    }

    public boolean isLocked() {
        return status == AccountStatus.LOCKED;
    }

    public boolean isDeleted() {
        return status == AccountStatus.DELETED;
    }

    /**
     * Removes everything that names the person: email, password, mobile number, name and roles. The id stays, so
     * orders and the audit log still point at an account, and the email and number are free to sign up again.
     */
    public void delete(Instant now) {
        if (isDeleted()) {
            throw new IllegalStateException("account " + id + " is already deleted");
        }
        this.email = null;
        this.passwordHash = null;
        this.mobileNumber = null;
        this.mobileNumberVerifiedAt = null;
        this.displayName = DELETED_DISPLAY_NAME;
        this.roles.clear();
        this.status = AccountStatus.DELETED;
        this.deletedAt = Objects.requireNonNull(now, "now must not be null");
    }

    /** Returns false when the account already has the role. */
    public boolean grantRole(Role role) {
        return roles.add(Objects.requireNonNull(role, "role must not be null"));
    }

    /** Returns false when the account does not have the role. */
    public boolean revokeRole(Role role) {
        return roles.remove(Objects.requireNonNull(role, "role must not be null"));
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    public Set<Role> getRoles() {
        return roles.isEmpty() ? EnumSet.noneOf(Role.class) : EnumSet.copyOf(roles);
    }

    private static String requireMaxLength(String value, int maxLength, String fieldName) {
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + " must be at most " + maxLength + " characters");
        }
        return value;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }
}