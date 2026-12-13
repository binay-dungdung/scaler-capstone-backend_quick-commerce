package com.binaydungdung.quickcommerce.identity.token.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtPropertiesTest {

    private static final List<JwtProperties.SigningKeyProperties> ONE_KEY =
            List.of(new JwtProperties.SigningKeyProperties("key-1", "secret-pem", null));

    @Test
    void createWhenUnsetShouldUse15MinutesAnd30Days() {
        JwtProperties properties = new JwtProperties("issuer", "audience", ONE_KEY, null, null);

        assertThat(properties.accessTokenTtl()).isEqualTo(Duration.ofMinutes(15));
        assertThat(properties.refreshTokenTtl()).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void createWhenIssuerIsMissingShouldThrowException() {
        assertThatThrownBy(() -> new JwtProperties(" ", "audience", ONE_KEY, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.jwt.issuer must be set");
    }

    @Test
    void createWhenNoSigningKeyShouldThrowException() {
        assertThatThrownBy(() -> new JwtProperties("issuer", "audience", List.of(), null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.jwt.signing-keys must list at least one key");
        assertThatThrownBy(() -> new JwtProperties("issuer", "audience", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.jwt.signing-keys must list at least one key");
    }

    @Test
    void createWhenKeyLacksIdOrPrivateKeyShouldThrowException() {
        List<JwtProperties.SigningKeyProperties> noId = List.of(new JwtProperties.SigningKeyProperties("key-1", "pem", null),
                new JwtProperties.SigningKeyProperties(" ", "pem", Instant.parse("2026-12-01T00:00:00Z")));
        List<JwtProperties.SigningKeyProperties> noPrivateKey = List.of(new JwtProperties.SigningKeyProperties("key-1", null, null));

        assertThatThrownBy(() -> new JwtProperties("issuer", "audience", noId, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.jwt.signing-keys[1].key-id must be set");
        assertThatThrownBy(() -> new JwtProperties("issuer", "audience", noPrivateKey, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.jwt.signing-keys[0].private-key must be set");
    }

    @Test
    void createWhenRefreshTokenDoesNotOutliveAccessTokenShouldThrowException() {
        assertThatThrownBy(() -> new JwtProperties("issuer", "audience", ONE_KEY,
                Duration.ofHours(1), Duration.ofMinutes(30)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("refresh-token-ttl");
    }

    @Test
    void toStringShouldHidePrivateKeys() {
        JwtProperties properties = new JwtProperties("issuer", "audience", ONE_KEY, null, null);

        assertThat(properties.toString()).doesNotContain("secret-pem").contains("keyId=key-1, privateKey=****");
    }
}