package com.binaydungdung.quickcommerce.identity.security;


import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("identity.jwt")
public record JwtProperties(
        String issuer,
        String audience,
        String keyId,
        String privateKey,
        Duration accessTokenTtl,
        Duration refreshTokenTtl
) {

    public JwtProperties {
        requireText(issuer, "issuer");
        requireText(audience, "audience");
        requireText(keyId, "key-id");
        requireText(privateKey, "private-key");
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
        return "JwtProperties[issuer=" + issuer + ", audience=" + audience + ", keyId=" + keyId
                + ", privateKey=****, accessTokenTtl=" + accessTokenTtl + ", refreshTokenTtl=" + refreshTokenTtl + "]";
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("identity.jwt." + name + " must be set");
        }
    }
}