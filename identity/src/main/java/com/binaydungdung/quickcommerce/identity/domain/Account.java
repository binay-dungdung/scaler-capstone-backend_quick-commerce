package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.api.Role;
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

    static final int MAX_EMAIL_LENGTH = 254;
    static final int MAX_DISPLAY_NAME_LENGTH = 100;

    @Id
    private UUID id;

    @Column(nullable = false, length = MAX_EMAIL_LENGTH)
    private String email;

    @Convert(converter = PasswordHashConverter.class)
    @Column(name = "password_hash", nullable = false, length = 100)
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

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private Account(UUID id, String email, PasswordHash passwordHash, String displayName,
                    Set<Role> roles, AccountStatus status, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = requireMaxLength(normaliseEmail(email), MAX_EMAIL_LENGTH, "email");
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash must not be null");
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

    public static String normaliseEmail(String email) {
        return requireNonBlank(email, "email").trim().toLowerCase(Locale.ROOT);
    }

    public void changePassword(PasswordHash newHash) {
        this.passwordHash = Objects.requireNonNull(newHash, "newHash must not be null");
    }

    public void lock() {
        this.status = AccountStatus.LOCKED;
    }

    public void unlock() {
        this.status = AccountStatus.ACTIVE;
    }

    public boolean isLocked() {
        return status == AccountStatus.LOCKED;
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