package com.binaydungdung.quickcommerce.identity.token.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenCheckPropertiesTest {

    private static final String KEY_SET_URI = "http://localhost:8080/.well-known/jwks.json";

    @Test
    void createWhenUnsetShouldUse15MinutesAndShortKeySetTimeouts() {
        TokenCheckProperties properties =
                new TokenCheckProperties(KEY_SET_URI, "issuer", "audience", null, null, null);

        assertThat(properties.accessTokenTtl()).isEqualTo(Duration.ofMinutes(15));
        assertThat(properties.keySetConnectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.keySetReadTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void createWhenKeySetUriIsMissingShouldThrowException() {
        assertThatThrownBy(() -> new TokenCheckProperties(" ", "issuer", "audience", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.token-check.key-set-uri must be set");
    }

    @Test
    void createWhenIssuerOrAudienceIsMissingShouldThrowException() {
        assertThatThrownBy(() -> new TokenCheckProperties(KEY_SET_URI, null, "audience", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.token-check.issuer must be set");
        assertThatThrownBy(() -> new TokenCheckProperties(KEY_SET_URI, "issuer", "", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.token-check.audience must be set");
    }

    @Test
    void createWhenTimeIsNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> new TokenCheckProperties(KEY_SET_URI, "issuer", "audience", Duration.ZERO, null,
                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.token-check.access-token-ttl must be positive");
        assertThatThrownBy(() -> new TokenCheckProperties(KEY_SET_URI, "issuer", "audience", null,
                Duration.ofSeconds(-1), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("identity.token-check.key-set-connect-timeout must be positive");
    }
}
