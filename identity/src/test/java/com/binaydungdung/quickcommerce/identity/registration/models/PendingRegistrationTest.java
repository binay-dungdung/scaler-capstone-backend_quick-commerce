package com.binaydungdung.quickcommerce.identity.registration.models;

import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PendingRegistrationTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofHours(24));
    private static final PasswordHash HASH = new PasswordHash("$2a$10$hash");

    @Test
    void createShouldNormaliseEmailAndTrimDisplayName() {
        PendingRegistration registration =
                PendingRegistration.create(" Binay@Example.COM ", HASH, "  Binay ", "a".repeat(64), NOW, EXPIRES);

        assertThat(registration.getEmail()).isEqualTo("binay@example.com");
        assertThat(registration.getDisplayName()).isEqualTo("Binay");
        assertThat(registration.getPasswordHash()).isEqualTo(HASH);
        assertThat(registration.getConfirmedAt()).isNull();
    }

    @Test
    void createWhenDisplayNameIsBlankOrTooLongShouldThrowException() {
        assertThatThrownBy(() -> PendingRegistration.create("binay@example.com", HASH, " ", "a".repeat(64), NOW,
                EXPIRES)).hasMessage("displayName must not be blank");
        assertThatThrownBy(() -> PendingRegistration.create("binay@example.com", HASH, "b".repeat(101),
                "a".repeat(64), NOW, EXPIRES)).hasMessage("displayName must be at most 100 characters");
    }

    @Test
    void createWhenExpiryIsNotAfterCreationShouldThrowException() {
        assertThatThrownBy(() -> PendingRegistration.create("binay@example.com", HASH, "Binay", "a".repeat(64), NOW,
                NOW)).hasMessage("expiresAt must be after createdAt");
    }
}