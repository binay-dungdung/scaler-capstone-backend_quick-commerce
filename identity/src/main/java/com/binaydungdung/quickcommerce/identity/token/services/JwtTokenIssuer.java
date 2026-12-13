package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.token.configs.JwtProperties;
import com.binaydungdung.quickcommerce.identity.token.models.IssuedAccessToken;
import com.binaydungdung.quickcommerce.identity.token.models.JwtSigningKey;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;

@Component
public class JwtTokenIssuer implements TokenIssuer {

    private static final int REFRESH_TOKEN_BYTES = 32;

    private final JwtSigningKeys signingKeys;
    private final String issuer;
    private final String audience;
    private final Duration accessTokenTtl;
    private final Duration refreshTokenTtl;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public JwtTokenIssuer(JwtProperties properties, JwtSigningKeys signingKeys, Clock clock) {
        this.signingKeys = signingKeys;
        this.issuer = properties.issuer();
        this.audience = properties.audience();
        this.accessTokenTtl = properties.accessTokenTtl();
        this.refreshTokenTtl = properties.refreshTokenTtl();
        this.clock = clock;
    }

    @Override
    public IssuedAccessToken issueAccessToken(Account account, SessionId sessionId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plus(accessTokenTtl);
        List<String> roles = account.getRoles().stream().map(Enum::name).sorted().toList();
        JwtSigningKey signingKey = signingKeys.signingKey();

        String token = Jwts.builder()
                .header().keyId(signingKey.keyId()).and()
                .issuer(issuer)
                .audience().add(audience).and()
                .subject(account.getId().toString())
                .claim(AccessTokenClaims.SESSION_ID, sessionId.value().toString())
                .claim(AccessTokenClaims.EMAIL, account.getEmail())
                .claim(AccessTokenClaims.ROLES, roles)
                .issuedAt(Date.from(now))
                .notBefore(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey.privateKey(), Jwts.SIG.RS256)
                .compact();

        return new IssuedAccessToken(token, expiresAt);
    }

    @Override
    public String newRefreshToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Override
    public String hashRefreshToken(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    @Override
    public Duration refreshTokenTtl() {
        return refreshTokenTtl;
    }
}