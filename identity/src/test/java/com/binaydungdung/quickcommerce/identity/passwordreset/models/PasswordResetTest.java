package com.binaydungdung.quickcommerce.identity.passwordreset.models;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordResetTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final String TOKEN_HASH = "a".repeat(64);

    @Test
    void createShouldBeUnusedAndBelongToAccount() {
        PasswordReset reset = PasswordReset.create(ACCOUNT_ID, TOKEN_HASH, NOW, NOW.plus(Duration.ofMinutes(30)));

        assertThat(reset.getId()).isNotNull();
        assertThat(reset.getAccountId()).isEqualTo(ACCOUNT_ID);
        assertThat(reset.getTokenHash()).isEqualTo(TOKEN_HASH);
        assertThat(reset.getCreatedAt()).isEqualTo(NOW);
        assertThat(reset.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
        assertThat(reset.getUsedAt()).isNull();
    }

    @Test
    void createShouldGiveEachResetItsOwnId() {
        PasswordReset first = PasswordReset.create(ACCOUNT_ID, TOKEN_HASH, NOW, NOW.plusSeconds(60));
        PasswordReset second = PasswordReset.create(ACCOUNT_ID, TOKEN_HASH, NOW, NOW.plusSeconds(60));

        assertThat(first.getId()).isNotEqualTo(second.getId());
    }

    @Test
    void createWhenExpiryIsNotAfterCreationShouldThrowException() {
        assertThatThrownBy(() -> PasswordReset.create(ACCOUNT_ID, TOKEN_HASH, NOW, NOW))
                .hasMessage("expiresAt must be after createdAt");
        assertThatThrownBy(() -> PasswordReset.create(null, TOKEN_HASH, NOW, NOW.plusSeconds(60)))
                .hasMessage("accountId must not be null");
        assertThatThrownBy(() -> PasswordReset.create(ACCOUNT_ID, null, NOW, NOW.plusSeconds(60)))
                .hasMessage("tokenHash must not be null");
    }
}