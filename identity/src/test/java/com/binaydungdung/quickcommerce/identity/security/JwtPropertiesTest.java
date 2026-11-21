package com.binaydungdung.quickcommerce.identity.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtPropertiesTest {

    @Test
    void lifetimesDefaultTo15MinutesAnd30Days() {
        JwtProperties properties = new JwtProperties("issuer", "audience", "key-1", "pem", null, null);

        assertThat(properties.accessTokenTtl()).isEqualTo(Duration.ofMinutes(15));
        assertThat(properties.refreshTokenTtl()).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void missingIssuerFailsAtStartup() {
        assertThatThrownBy(() -> new JwtProperties(" ", "audience", "key-1", "pem", null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.jwt.issuer must be set");
    }

    @Test
    void refreshTokenMustOutliveTheAccessToken() {
        assertThatThrownBy(() -> new JwtProperties("issuer", "audience", "key-1", "pem",
                Duration.ofHours(1), Duration.ofMinutes(30)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("refresh-token-ttl");
    }

    @Test
    void toStringHidesThePrivateKey() {
        JwtProperties properties = new JwtProperties("issuer", "audience", "key-1", "secret-pem", null, null);

        assertThat(properties.toString()).doesNotContain("secret-pem").contains("privateKey=****");
    }
}