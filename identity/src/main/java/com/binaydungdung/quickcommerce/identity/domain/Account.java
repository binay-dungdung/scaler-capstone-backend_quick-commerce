package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.Role;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class Account {

    static final int MAX_EMAIL_LENGTH = 254;
    static final int MAX_DISPLAY_NAME_LENGTH = 100;

    private final AccountId id;
    private final String email;
    private PasswordHash passwordHash;
    private final String displayName;
    private final Set<Role> roles;
    private AccountStatus status;
    private final Instant createdAt;

    private Account(AccountId id, String email, PasswordHash passwordHash, String displayName,
                    Set<Role> roles, AccountStatus status, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = requireMaxLength(normaliseEmail(email), MAX_EMAIL_LENGTH, "email");
        this.displayName = requireMaxLength(requireNonBlank(displayName, "displayName").trim(),
                MAX_DISPLAY_NAME_LENGTH, "displayName");
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash must not be null");
        this.roles = roles.isEmpty() ? EnumSet.noneOf(Role.class) : EnumSet.copyOf(roles);
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static Account register(AccountId id, String email, PasswordHash passwordHash,
                                   String displayName, Instant now) {
        return new Account(id, email, passwordHash, displayName,
                EnumSet.of(Role.CUSTOMER), AccountStatus.ACTIVE, now);
    }

    public static Account restore(AccountId id, String email, PasswordHash passwordHash,
                                       String displayName, Set<Role> roles, AccountStatus status,
                                       Instant createdAt) {
        return new Account(id, email, passwordHash, displayName, roles, status, createdAt);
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

    public AccountId id() {
        return id;
    }

    public String email() {
        return email;
    }

    public PasswordHash passwordHash() {
        return passwordHash;
    }

    public String displayName() {
        return displayName;
    }

    public Set<Role> roles() {
        return roles.isEmpty() ? EnumSet.noneOf(Role.class) : EnumSet.copyOf(roles);
    }

    public AccountStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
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