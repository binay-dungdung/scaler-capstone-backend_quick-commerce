package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenIssuerTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private static final JwtProperties PROPERTIES = new JwtProperties("https://auth.binaydungdung.test",
            "quick-commerce-api", "2026-11-key-1", TestKeys.pem(TestKeys.RSA_2048),
            Duration.ofMinutes(15), Duration.ofDays(30));

    private final JwtTokenIssuer issuer = new JwtTokenIssuer(PROPERTIES, signingKey(PROPERTIES), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void accessTokenIsSignedWithRs256AndNamesItsKey() {
        Jws<Claims> jws = parse(issuer.issueAccessToken(account(), SessionId.newId()).token());

        assertThat(jws.getHeader().getAlgorithm()).isEqualTo("RS256");
        assertThat(jws.getHeader().getKeyId()).isEqualTo("2026-11-key-1");
    }

    @Test
    void accessTokenCarriesIssuerAudienceSubjectSessionAndRoles() {
        Account account = account();
        SessionId sessionId = SessionId.newId();

        Claims claims = parse(issuer.issueAccessToken(account, sessionId).token()).getPayload();

        assertThat(claims.getIssuer()).isEqualTo("https://auth.binaydungdung.test");
        assertThat(claims.getAudience()).containsExactly("quick-commerce-api");
        assertThat(claims.getSubject()).isEqualTo(account.getId().toString());
        assertThat(claims.get("sid", String.class)).isEqualTo(sessionId.value().toString());
        assertThat(claims.get("email", String.class)).isEqualTo("binay@example.com");
        assertThat(claims.get("roles")).asList().containsExactly("CUSTOMER");
    }

    @Test
    void accessTokenTimesComeFromTheInjectedClock() {
        IssuedAccessToken issued = issuer.issueAccessToken(account(), SessionId.newId());

        Claims claims = Jwts.parser().verifyWith(TestKeys.RSA_2048.getPublic())
                .clock(() -> Date.from(NOW)).build()
                .parseSignedClaims(issued.token()).getPayload();
        assertThat(claims.getIssuedAt().toInstant()).isEqualTo(NOW);
        assertThat(claims.getNotBefore().toInstant()).isEqualTo(NOW);
        assertThat(claims.getExpiration().toInstant()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(issued.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void accessTokenIsRejectedByAnotherPublicKey() {
        String token = issuer.issueAccessToken(account(), SessionId.newId()).token();

        assertThatThrownBy(() -> Jwts.parser().verifyWith(TestKeys.generate(2048).getPublic())
                .clock(() -> Date.from(NOW)).build().parseSignedClaims(token))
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

    private static Jws<Claims> parse(String token) {
        return Jwts.parser().verifyWith(TestKeys.RSA_2048.getPublic())
                .requireIssuer("https://auth.binaydungdung.test")
                .requireAudience("quick-commerce-api")
                .clock(() -> Date.from(NOW))
                .build()
                .parseSignedClaims(token);
    }

    private static Account account() {
        return Account.register("binay@example.com", new PasswordHash("hashed"), "Binay", NOW);
    }

    private static JwtSigningKey signingKey(JwtProperties properties) {
        return JwtSigningKey.fromPem(properties.keyId(), properties.privateKey());
    }
}