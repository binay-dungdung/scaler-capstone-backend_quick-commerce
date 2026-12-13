package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.TestKeys;
import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.token.configs.JwtProperties;
import com.binaydungdung.quickcommerce.identity.token.models.IssuedAccessToken;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenIssuerTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private static final JwtProperties PROPERTIES = new JwtProperties("https://auth.binaydungdung.test",
            "quick-commerce-api", List.of(new JwtProperties.SigningKeyProperties("2026-11-key-1", "unused-here", null)),
            Duration.ofMinutes(15), Duration.ofDays(30));
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final JwtTokenIssuer issuer =
            new JwtTokenIssuer(PROPERTIES, TestKeys.onlyKey("2026-11-key-1", TestKeys.RSA_2048, CLOCK), CLOCK);

    @Test
    void issueAccessTokenShouldSignWithRs256AndNameKey() {
        Jws<Claims> jws = parse(issuer.issueAccessToken(account(), SessionId.newId()).token());

        assertThat(jws.getHeader().getAlgorithm()).isEqualTo("RS256");
        assertThat(jws.getHeader().getKeyId()).isEqualTo("2026-11-key-1");
    }

    @Test
    void issueAccessTokenWhenNextKeyStartedShouldSignWithIt() {
        KeyPair nextPair = TestKeys.generate(2048);
        MovableClock clock = new MovableClock(NOW);
        JwtSigningKeys keys = new JwtSigningKeys(List.of(
                TestKeys.signingKey("2026-11-key-1", TestKeys.RSA_2048, null),
                TestKeys.signingKey("2026-11-key-2", nextPair, NOW.plusSeconds(60))),
                TestKeys.KEEP_AFTER_REPLACED, clock);
        JwtTokenIssuer rotatingIssuer = new JwtTokenIssuer(PROPERTIES, keys, clock);

        String before = rotatingIssuer.issueAccessToken(account(), SessionId.newId()).token();
        clock.moveBy(Duration.ofSeconds(60));
        String after = rotatingIssuer.issueAccessToken(account(), SessionId.newId()).token();

        assertThat(parse(before).getHeader().getKeyId()).isEqualTo("2026-11-key-1");
        Jws<Claims> afterJws = Jwts.parser().verifyWith(nextPair.getPublic())
                .clock(() -> Date.from(NOW.plusSeconds(60))).build().parseSignedClaims(after);
        assertThat(afterJws.getHeader().getKeyId()).isEqualTo("2026-11-key-2");
    }

    @Test
    void issueAccessTokenShouldCarryIssuerAudienceSubjectSessionAndRoles() {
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
    void issueAccessTokenShouldTakeTimesFromClock() {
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
    void issueAccessTokenWhenCheckedWithAnotherKeyShouldBeRejected() {
        String token = issuer.issueAccessToken(account(), SessionId.newId()).token();

        assertThatThrownBy(() -> Jwts.parser().verifyWith(TestKeys.generate(2048).getPublic())
                .clock(() -> Date.from(NOW)).build().parseSignedClaims(token))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    void newRefreshTokenShouldBeRandomAndUrlSafe() {
        String first = issuer.newRefreshToken();
        String second = issuer.newRefreshToken();

        assertThat(first).isNotEqualTo(second).hasSize(43).matches("[A-Za-z0-9_-]+");
    }

    @Test
    void hashRefreshTokenShouldReturnStableSha256Hex() {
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
}