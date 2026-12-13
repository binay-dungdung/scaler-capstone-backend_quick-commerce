package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.TestKeys;
import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.token.configs.JwtProperties;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccessTokenDecoderTest {

    private static final Instant NOW = Instant.parse("2026-11-23T10:00:00Z");
    private static final String KEY_ID = "2026-11-key-1";
    private static final JwtProperties PROPERTIES = properties("https://auth.binaydungdung.test", "quick-commerce-api");

    private final AuthenticationService authenticationService = mock(AuthenticationService.class);
    private final JwtTokenIssuer issuer = issuerFor(PROPERTIES, TestKeys.RSA_2048);
    private final Account account = Account.register("binay@example.com", new PasswordHash("$2a$10$hash"), "Binay", NOW);
    private final SessionId sessionId = SessionId.newId();

    @Test
    void decodeWhenIssuedForActiveSessionShouldAccept() {
        when(authenticationService.isSessionActive(sessionId)).thenReturn(true);

        Jwt jwt = decoderAt(NOW).decode(tokenFor(issuer));

        assertThat(jwt.getSubject()).isEqualTo(account.getId().toString());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(sessionId.value().toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("CUSTOMER");
        verify(authenticationService).isSessionActive(sessionId);
    }

    @Test
    void decodeWhenExpiredWithinClockSkewShouldAccept() {
        when(authenticationService.isSessionActive(sessionId)).thenReturn(true);
        Instant justAfterExpiry = NOW.plus(Duration.ofMinutes(15)).plus(AccessTokenDecoder.CLOCK_SKEW).minusSeconds(1);

        assertThat(decoderAt(justAfterExpiry).decode(tokenFor(issuer)).getSubject())
                .isEqualTo(account.getId().toString());
    }

    @Test
    void decodeWhenExpiredShouldRejectWithoutCheckingSession() {
        Instant afterExpiry = NOW.plus(Duration.ofMinutes(15)).plus(AccessTokenDecoder.CLOCK_SKEW).plusSeconds(1);

        assertThatThrownBy(() -> decoderAt(afterExpiry).decode(tokenFor(issuer)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("expired");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenUsedBeforeStartTimeShouldReject() {
        Instant tooEarly = NOW.minus(AccessTokenDecoder.CLOCK_SKEW).minusSeconds(1);

        assertThatThrownBy(() -> decoderAt(tooEarly).decode(tokenFor(issuer)))
                .isInstanceOf(JwtValidationException.class);
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenIssuerDiffersShouldReject() {
        JwtTokenIssuer otherIssuer = issuerFor(properties("https://auth.someone-else.test", "quick-commerce-api"),
                TestKeys.RSA_2048);

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(otherIssuer)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("iss");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenAudienceDiffersShouldReject() {
        JwtTokenIssuer otherAudience = issuerFor(properties("https://auth.binaydungdung.test", "some-other-api"),
                TestKeys.RSA_2048);

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(otherAudience)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("aud");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenSignedWithAnotherKeyUnderOurKeyIdShouldReject() {
        JwtTokenIssuer otherKey = issuerFor(PROPERTIES, TestKeys.generate(2048));

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(otherKey)))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("Invalid signature");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenKeyIdIsUnknownShouldReject() {
        String token = Jwts.builder().header().keyId("someone-elses-key").and()
                .subject(account.getId().toString())
                .signWith(TestKeys.RSA_2048.getPrivate(), Jwts.SIG.RS256)
                .compact();

        assertThatThrownBy(() -> decoderAt(NOW).decode(token))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("no matching key");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenKeyIdIsMissingShouldReject() {
        String token = Jwts.builder()
                .subject(account.getId().toString())
                .signWith(TestKeys.RSA_2048.getPrivate(), Jwts.SIG.RS256)
                .compact();

        assertThatThrownBy(() -> decoderAt(NOW).decode(token))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("no matching key");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenRotatingShouldAcceptOldAndNewKeys() {
        when(authenticationService.isSessionActive(sessionId)).thenReturn(true);
        KeyPair nextPair = TestKeys.generate(2048);
        MovableClock clock = new MovableClock(NOW.minusSeconds(1));
        JwtSigningKeys keys = rotatingKeys(nextPair, clock);
        JwtTokenIssuer rotatingIssuer = new JwtTokenIssuer(PROPERTIES, keys, clock);
        JwtDecoder decoder = AccessTokenDecoder.create(PROPERTIES, keys, clock, authenticationService);

        String fromOldKey = tokenFor(rotatingIssuer);
        clock.moveBy(Duration.ofSeconds(1));
        String fromNewKey = tokenFor(rotatingIssuer);
        clock.moveBy(Duration.ofMinutes(14));

        assertThat(decoder.decode(fromOldKey).getHeaders()).containsEntry("kid", KEY_ID);
        assertThat(decoder.decode(fromNewKey).getHeaders()).containsEntry("kid", "2026-11-key-2");
    }

    @Test
    void decodeWhenKeyWasDroppedShouldRejectUnexpiredToken() {
        MovableClock clock = new MovableClock(NOW);
        JwtSigningKeys keys = rotatingKeys(TestKeys.generate(2048), clock);
        JwtDecoder decoder = AccessTokenDecoder.create(PROPERTIES, keys, clock, authenticationService);
        String longLived = Jwts.builder().header().keyId(KEY_ID).and()
                .issuer("https://auth.binaydungdung.test")
                .audience().add("quick-commerce-api").and()
                .subject(account.getId().toString())
                .claim("sid", sessionId.value().toString())
                .expiration(Date.from(NOW.plus(Duration.ofDays(1))))
                .signWith(TestKeys.RSA_2048.getPrivate(), Jwts.SIG.RS256)
                .compact();

        clock.moveBy(TestKeys.KEEP_AFTER_REPLACED);

        assertThatThrownBy(() -> decoder.decode(longLived))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("no matching key");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenUnsignedShouldReject() {
        String header = base64Url("{\"alg\":\"none\"}");
        String payload = base64Url("{\"iss\":\"https://auth.binaydungdung.test\",\"aud\":\"quick-commerce-api\","
                + "\"sub\":\"" + account.getId() + "\",\"sid\":\"" + sessionId.value() + "\",\"exp\":"
                + NOW.plusSeconds(600).getEpochSecond() + "}");

        assertThatThrownBy(() -> decoderAt(NOW).decode(header + "." + payload + "."))
                .isInstanceOf(BadJwtException.class);
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenSessionEndedShouldReject() {
        when(authenticationService.isSessionActive(any())).thenReturn(false);

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(issuer)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("The session for this token has ended");
    }

    @Test
    void decodeWhenSessionIdIsMissingOrInvalidShouldReject() {
        String noSession = signed(null);
        String badSession = signed("not-a-uuid");

        assertThatThrownBy(() -> decoderAt(NOW).decode(noSession))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("The token has no valid session id");
        assertThatThrownBy(() -> decoderAt(NOW).decode(badSession))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("The token has no valid session id");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void decodeWhenExpiryIsMissingShouldReject() {
        String noExpiry = Jwts.builder().header().keyId(KEY_ID).and()
                .issuer("https://auth.binaydungdung.test")
                .audience().add("quick-commerce-api").and()
                .subject(account.getId().toString())
                .claim("sid", sessionId.value().toString())
                .signWith(TestKeys.RSA_2048.getPrivate(), Jwts.SIG.RS256)
                .compact();

        assertThatThrownBy(() -> decoderAt(NOW).decode(noExpiry))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("exp");
        verifyNoInteractions(authenticationService);
    }

    private String tokenFor(JwtTokenIssuer tokenIssuer) {
        return tokenIssuer.issueAccessToken(account, sessionId).token();
    }

    private String signed(String sid) {
        var builder = Jwts.builder().header().keyId(KEY_ID).and()
                .issuer("https://auth.binaydungdung.test")
                .audience().add("quick-commerce-api").and()
                .subject(account.getId().toString())
                .expiration(Date.from(NOW.plusSeconds(600)));
        if (sid != null) {
            builder.claim("sid", sid);
        }
        return builder.signWith(TestKeys.RSA_2048.getPrivate(), Jwts.SIG.RS256).compact();
    }

    private JwtDecoder decoderAt(Instant now) {
        Clock clock = clockAt(now);
        return AccessTokenDecoder.create(PROPERTIES, TestKeys.onlyKey(KEY_ID, TestKeys.RSA_2048, clock), clock,
                authenticationService);
    }

    /** Our key signs until NOW, then 2026-11-key-2 takes over. */
    private static JwtSigningKeys rotatingKeys(KeyPair nextPair, Clock clock) {
        return new JwtSigningKeys(List.of(TestKeys.signingKey(KEY_ID, TestKeys.RSA_2048, null),
                TestKeys.signingKey("2026-11-key-2", nextPair, NOW)), TestKeys.KEEP_AFTER_REPLACED, clock);
    }

    private static Clock clockAt(Instant now) {
        return Clock.fixed(now, ZoneOffset.UTC);
    }

    private static JwtProperties properties(String issuer, String audience) {
        return new JwtProperties(issuer, audience, List.of(new JwtProperties.SigningKeyProperties(KEY_ID, "unused-here",
                null)), Duration.ofMinutes(15), Duration.ofDays(30));
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static JwtTokenIssuer issuerFor(JwtProperties properties, KeyPair keyPair) {
        Clock clock = clockAt(NOW);
        return new JwtTokenIssuer(properties, TestKeys.onlyKey(KEY_ID, keyPair, clock), clock);
    }
}