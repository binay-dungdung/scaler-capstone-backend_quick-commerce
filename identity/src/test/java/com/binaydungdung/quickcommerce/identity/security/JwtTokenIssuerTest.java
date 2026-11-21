package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import io.jsonwebtoken.security.WeakKeyException;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenIssuerTest {

    private static final byte[] SECRET = "test-secret-that-is-at-least-32-bytes!".getBytes(StandardCharsets.UTF_8);
    private static final String BASE64_SECRET = Base64.getEncoder().encodeToString(SECRET);

    private final JwtTokenIssuer issuer =
            new JwtTokenIssuer(BASE64_SECRET, Duration.ofMinutes(15), Duration.ofDays(30));

    @Test
    void accessTokenCarriesAccountIdSessionIdEmailRolesAndExpiry() {
        Account account = Account.register(AccountId.newId(), "binay@example.com",
                new PasswordHash("hashed"), "Binay", Instant.now());
        SessionId sessionId = SessionId.newId();

        IssuedAccessToken issued = issuer.issueAccessToken(account, sessionId);

        Claims claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(SECRET)).build()
                .parseSignedClaims(issued.token()).getPayload();
        assertThat(claims.getSubject()).isEqualTo(account.id().value().toString());
        assertThat(claims.get("sid", String.class)).isEqualTo(sessionId.value().toString());
        assertThat(claims.get("email", String.class)).isEqualTo("binay@example.com");
        assertThat(claims.get("roles")).asList().containsExactly("CUSTOMER");
        assertThat(claims.getExpiration().toInstant()).isEqualTo(issued.expiresAt());
        assertThat(Duration.between(claims.getIssuedAt().toInstant(), issued.expiresAt()))
                .isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void accessTokenIsRejectedWithADifferentKey() {
        Account account = Account.register(AccountId.newId(), "binay@example.com",
                new PasswordHash("hashed"), "binay", Instant.now());
        String token = issuer.issueAccessToken(account, SessionId.newId()).token();
        SecretKey otherKey = Keys.hmacShaKeyFor("another-secret-that-is-32-bytes-long!".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> Jwts.parser().verifyWith(otherKey).build().parseSignedClaims(token))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    void refreshTokensAreRandomAndUrlSafe() {
        String first = issuer.newRefreshToken();
        String second = issuer.newRefreshToken();

        assertThat(first).isNotEqualTo(second).hasSize(43).matches("[A-Za-z0-9_-]+");
    }

    @Test
    void refreshTokenHashIsStableSha256Hex() {
        String hash = issuer.hashRefreshToken("raw-token");

        assertThat(hash).isEqualTo(issuer.hashRefreshToken("raw-token")).hasSize(64).matches("[0-9a-f]+");
        assertThat(issuer.hashRefreshToken("raw-token-2")).isNotEqualTo(hash);
    }

    @Test
    void secretShorterThan256BitsIsRejected() {
        String shortSecret = Base64.getEncoder().encodeToString("too-short".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> new JwtTokenIssuer(shortSecret, Duration.ofMinutes(15), Duration.ofDays(30)))
                .isInstanceOf(WeakKeyException.class);
    }
}