package com.binaydungdung.quickcommerce.identity.otp.models;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtpCodeTest {

    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");
    private static final String HASH = "a".repeat(64);

    @Test
    void canBeUsedShouldBeTrueUntilExpiry() {
        OtpCode code = newCode();

        assertThat(code.canBeUsed(NOW)).isTrue();
        assertThat(code.canBeUsed(NOW.plus(Duration.ofMinutes(5)).minusMillis(1))).isTrue();
        assertThat(code.canBeUsed(NOW.plus(Duration.ofMinutes(5)))).isFalse();
        assertThat(code.isFor(NUMBER)).isTrue();
        assertThat(code.isFor(new MobileNumber("+919812345678"))).isFalse();
    }

    @Test
    void countWrongTryWhenLastAllowedShouldEndCode() {
        OtpCode code = newCode();

        assertThat(code.countWrongTry(3, NOW)).isFalse();
        assertThat(code.countWrongTry(3, NOW)).isFalse();
        assertThat(code.countWrongTry(3, NOW)).isTrue();

        assertThat(code.getWrongTries()).isEqualTo(3);
        assertThat(code.getEndReason()).isEqualTo(OtpEndReason.TOO_MANY_TRIES);
        assertThat(code.canBeUsed(NOW)).isFalse();
    }

    @Test
    void markUsedShouldStopCodeFromBeingUsedAgain() {
        OtpCode code = newCode();

        code.markUsed(NOW);

        assertThat(code.getEndReason()).isEqualTo(OtpEndReason.USED);
        assertThat(code.getEndedAt()).isEqualTo(NOW);
        assertThat(code.canBeUsed(NOW)).isFalse();
        assertThatThrownBy(() -> code.markUsed(NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void forLoginWhenExpiryIsNotAfterCreationShouldThrowException() {
        assertThatThrownBy(() -> OtpCode.forLogin(UUID.randomUUID(), NUMBER, HASH, NOW, NOW))
                .hasMessage("expiresAt must be after createdAt");
    }

    @Test
    void forLoginAndForAddingNumberShouldBelongToNumberOrAccount() {
        UUID accountId = UUID.randomUUID();

        OtpCode login = newCode();
        OtpCode add = OtpCode.forAddingNumber(UUID.randomUUID(), accountId, NUMBER, HASH, NOW,
                NOW.plus(Duration.ofMinutes(5)));

        assertThat(login.getAccountId()).isNull();
        assertThat(login.getPurpose()).isEqualTo(OtpPurpose.LOGIN);
        assertThat(add.getAccountId()).isEqualTo(accountId);
        assertThat(add.getPurpose()).isEqualTo(OtpPurpose.ADD_MOBILE_NUMBER);
        assertThatThrownBy(() -> OtpCode.forAddingNumber(UUID.randomUUID(), null, NUMBER, HASH, NOW,
                NOW.plus(Duration.ofMinutes(5)))).isInstanceOf(NullPointerException.class);
    }

    private static OtpCode newCode() {
        return OtpCode.forLogin(UUID.randomUUID(), NUMBER, HASH, NOW, NOW.plus(Duration.ofMinutes(5)));
    }
}
