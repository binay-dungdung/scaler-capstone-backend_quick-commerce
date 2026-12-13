package com.binaydungdung.quickcommerce.identity.password.services;

import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BCryptPasswordHasherTest {

    private final BCryptPasswordHasher hasher = new BCryptPasswordHasher(10);

    @Test
    void matchesShouldAcceptOnlyOriginalPassword() {
        PasswordHash hash = hasher.hash("long-enough");

        assertThat(hash.encodedValue()).isNotEqualTo("long-enough").startsWith("$2a$10$");
        assertThat(hasher.matches("long-enough", hash)).isTrue();
        assertThat(hasher.matches("Long-enough", hash)).isFalse();
    }

    @Test
    void hashWhenSamePasswordShouldGiveDifferentHashes() {
        assertThat(hasher.hash("long-enough")).isNotEqualTo(hasher.hash("long-enough"));
    }

    @Test
    void needsRehashWhenCostIsLowerShouldReturnTrue() {
        PasswordHash older = new PasswordHash(new BCryptPasswordEncoder(4).encode("long-enough"));
        BCryptPasswordHasher stronger = new BCryptPasswordHasher(11);

        assertThat(stronger.needsRehash(older)).isTrue();
        assertThat(stronger.needsRehash(stronger.hash("long-enough"))).isFalse();
    }

    @Test
    void createWhenStrengthIsOutsideSafeRangeShouldThrowException() {
        assertThatThrownBy(() -> new BCryptPasswordHasher(9)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BCryptPasswordHasher(17)).isInstanceOf(IllegalArgumentException.class);
    }
}