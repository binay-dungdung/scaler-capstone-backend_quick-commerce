package com.binaydungdung.quickcommerce.identity.password.services;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * The one place that decides whether a new password is acceptable. BCrypt reads only the first 72 bytes, so a longer
 * password is refused instead of being cut silently.
 */
public final class PasswordRules {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_BYTES = 72;

    private PasswordRules() {
    }

    public static Optional<AuthenticationFailure.WeakPassword> check(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH) {
            return Optional.of(new AuthenticationFailure.WeakPassword(
                    "Password must be at least " + MIN_LENGTH + " characters"));
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return Optional.of(new AuthenticationFailure.WeakPassword(
                    "Password must be at most " + MAX_BYTES + " bytes"));
        }
        return Optional.empty();
    }
}