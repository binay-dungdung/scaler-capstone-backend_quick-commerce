package com.binaydungdung.quickcommerce.identity.otp.services;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OtpHasherTest {

    private static final String SECRET = "otp-hasher-test-secret-at-least-32-chars";
    private static final UUID CODE_ID = UUID.fromString("5b1d7c2e-3f4a-4b5c-8d6e-7f8091a2b3c4");

    private final OtpHasher hasher = new OtpHasher(SECRET);

    @Test
    void newCodeShouldBeSixDigitsKeepingLeadingZeros() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String code = OtpHasher.newCode();
            assertThat(code).matches("[0-9]{6}");
            codes.add(code);
        }
        assertThat(codes).hasSizeGreaterThan(190);
    }

    @Test
    void matchesWhenCodeIsRightShouldReturnTrue() {
        String hash = hasher.hash(CODE_ID, "041977");

        assertThat(hash).hasSize(64).matches("[0-9a-f]+");
        assertThat(hasher.matches(CODE_ID, "041977", hash)).isTrue();
    }

    @Test
    void matchesWhenCodeOrIdIsWrongShouldReturnFalse() {
        String hash = hasher.hash(CODE_ID, "041977");

        assertThat(hasher.matches(CODE_ID, "041978", hash)).isFalse();
        assertThat(hasher.matches(UUID.randomUUID(), "041977", hash)).isFalse();
    }

    @Test
    void hashWhenSecretDiffersShouldDiffer() {
        assertThat(new OtpHasher("another-secret-that-is-32-chars-long!").hash(CODE_ID, "041977"))
                .isNotEqualTo(hasher.hash(CODE_ID, "041977"));
    }

    @Test
    void matchesWhenNotSixDigitsShouldReturnFalse() {
        String hash = hasher.hash(CODE_ID, "041977");

        assertThat(hasher.matches(CODE_ID, null, hash)).isFalse();
        assertThat(hasher.matches(CODE_ID, "41977", hash)).isFalse();
        assertThat(hasher.matches(CODE_ID, "04197a", hash)).isFalse();
        assertThat(hasher.matches(CODE_ID, " 041977", hash)).isFalse();
    }
}
