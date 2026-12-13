package com.binaydungdung.quickcommerce.identity.token.services;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RandomTokensTest {

    @Test
    void newTokenShouldBe32RandomBytesSafeForLinks() {
        String token = RandomTokens.newToken();

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(RandomTokens.newToken()).isNotEqualTo(token);
    }

    @Test
    void hashShouldReturnSha256AsLowercaseHex() {
        assertThat(RandomTokens.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}