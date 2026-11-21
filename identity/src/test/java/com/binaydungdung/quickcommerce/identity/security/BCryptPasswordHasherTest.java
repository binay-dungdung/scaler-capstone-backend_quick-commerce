package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BCryptPasswordHasherTest {

    private final BCryptPasswordHasher hasher = new BCryptPasswordHasher();

    @Test
    void hashMatchesOnlyTheOriginalPassword() {
        PasswordHash hash = hasher.hash("long-enough");

        assertThat(hash.encodedValue()).isNotEqualTo("long-enough").startsWith("$2a$");
        assertThat(hasher.matches("long-enough", hash)).isTrue();
        assertThat(hasher.matches("Long-enough", hash)).isFalse();
    }

    @Test
    void samePasswordGivesDifferentHashesEachTime() {
        assertThat(hasher.hash("long-enough")).isNotEqualTo(hasher.hash("long-enough"));
    }
}