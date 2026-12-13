package com.binaydungdung.quickcommerce.identity.token.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@ConfigurationProperties("identity.jwt")
public record JwtProperties(
        String issuer,
        String audience,
        List<SigningKeyProperties> signingKeys,
        Duration accessTokenTtl,
        Duration refreshTokenTtl
) {

    public JwtProperties {
        requireText(issuer, "issuer");
        requireText(audience, "audience");
        if (signingKeys == null || signingKeys.isEmpty()) {
            throw new IllegalArgumentException("identity.jwt.signing-keys must list at least one key");
        }
        for (int i = 0; i < signingKeys.size(); i++) {
            SigningKeyProperties key = signingKeys.get(i);
            if (key == null) {
                throw new IllegalArgumentException("identity.jwt.signing-keys[" + i + "] must be set");
            }
            requireText(key.keyId(), "signing-keys[" + i + "].key-id");
            requireText(key.privateKey(), "signing-keys[" + i + "].private-key");
        }
        signingKeys = List.copyOf(signingKeys);
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofDays(30) : refreshTokenTtl;
        if (accessTokenTtl.isNegative() || accessTokenTtl.isZero()) {
            throw new IllegalArgumentException("identity.jwt.access-token-ttl must be positive");
        }
        if (refreshTokenTtl.compareTo(accessTokenTtl) <= 0) {
            throw new IllegalArgumentException("identity.jwt.refresh-token-ttl must be longer than the access token TTL");
        }
    }

    @Override
    public String toString() {
        return "JwtProperties[issuer=" + issuer + ", audience=" + audience + ", signingKeys=" + signingKeys
                + ", accessTokenTtl=" + accessTokenTtl + ", refreshTokenTtl=" + refreshTokenTtl + "]";
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("identity.jwt." + name + " must be set");
        }
    }

    /**
     * One RSA key. {@code activeFrom} is when the key starts signing new tokens. Leave it empty for the first key,
     * which then signs from startup.
     */
    public record SigningKeyProperties(String keyId, String privateKey, Instant activeFrom) {

        @Override
        public String toString() {
            return "SigningKey[keyId=" + keyId + ", privateKey=****, activeFrom=" + activeFrom + "]";
        }
    }
}