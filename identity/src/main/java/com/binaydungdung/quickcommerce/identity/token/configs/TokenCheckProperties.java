package com.binaydungdung.quickcommerce.identity.token.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * How a server other than the identity server checks access tokens: where the identity server publishes its public
 * keys, and the issuer, audience and token lifetime it uses, which must match identity.jwt there. accessTokenTtl
 * sets how long an "ended" session is remembered in Redis, as on the identity server.
 */
@ConfigurationProperties("identity.token-check")
public record TokenCheckProperties(
        String keySetUri,
        String issuer,
        String audience,
        Duration accessTokenTtl,
        Duration keySetConnectTimeout,
        Duration keySetReadTimeout
) {

    public TokenCheckProperties {
        requireText(keySetUri, "key-set-uri");
        requireText(issuer, "issuer");
        requireText(audience, "audience");
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
        keySetConnectTimeout = keySetConnectTimeout == null ? Duration.ofSeconds(2) : keySetConnectTimeout;
        keySetReadTimeout = keySetReadTimeout == null ? Duration.ofSeconds(5) : keySetReadTimeout;
        requirePositive(accessTokenTtl, "access-token-ttl");
        requirePositive(keySetConnectTimeout, "key-set-connect-timeout");
        requirePositive(keySetReadTimeout, "key-set-read-timeout");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("identity.token-check." + name + " must be set");
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("identity.token-check." + name + " must be positive");
        }
    }
}
