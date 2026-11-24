package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccessTokenDecoderTest {

    private static final Instant NOW = Instant.parse("2026-11-23T10:00:00Z");
    private static final JwtProperties PROPERTIES = properties("https://auth.binaydungdung.test", "quick-commerce-api",
            TestKeys.pem(TestKeys.RSA_2048));

    private final AuthenticationService authenticationService = mock(AuthenticationService.class);
    private final JwtTokenIssuer issuer = issuerFor(PROPERTIES);
    private final Account account = Account.register("binay@example.com", new PasswordHash("$2a$10$hash"), "Binay", NOW);
    private final SessionId sessionId = SessionId.newId();

    @Test
    void acceptsATokenWeIssuedForAnActiveSession() {
        when(authenticationService.isSessionActive(sessionId)).thenReturn(true);

        Jwt jwt = decoderAt(NOW).decode(tokenFor(issuer));

        assertThat(jwt.getSubject()).isEqualTo(account.getId().toString());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(sessionId.value().toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("CUSTOMER");
        verify(authenticationService).isSessionActive(sessionId);
    }

    @Test
    void acceptsATokenThatExpiredWithinTheClockSkew() {
        when(authenticationService.isSessionActive(sessionId)).thenReturn(true);
        Instant justAfterExpiry = NOW.plus(Duration.ofMinutes(15)).plus(AccessTokenDecoder.CLOCK_SKEW).minusSeconds(1);

        assertThat(decoderAt(justAfterExpiry).decode(tokenFor(issuer)).getSubject())
                .isEqualTo(account.getId().toString());
    }

    @Test
    void rejectsAnExpiredTokenWithoutCheckingTheSession() {
        Instant afterExpiry = NOW.plus(Duration.ofMinutes(15)).plus(AccessTokenDecoder.CLOCK_SKEW).plusSeconds(1);

        assertThatThrownBy(() -> decoderAt(afterExpiry).decode(tokenFor(issuer)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("expired");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void rejectsATokenUsedBeforeItsStartTime() {
        Instant tooEarly = NOW.minus(AccessTokenDecoder.CLOCK_SKEW).minusSeconds(1);

        assertThatThrownBy(() -> decoderAt(tooEarly).decode(tokenFor(issuer)))
                .isInstanceOf(JwtValidationException.class);
        verifyNoInteractions(authenticationService);
    }

    @Test
    void rejectsATokenFromAnotherIssuer() {
        JwtTokenIssuer otherIssuer = issuerFor(properties("https://auth.someone-else.test",
                "quick-commerce-api", TestKeys.pem(TestKeys.RSA_2048)));

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(otherIssuer)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("iss");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void rejectsATokenMeantForAnotherApi() {
        JwtTokenIssuer otherAudience = issuerFor(properties("https://auth.binaydungdung.test",
                "some-other-api", TestKeys.pem(TestKeys.RSA_2048)));

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(otherAudience)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("aud");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void rejectsATokenSignedWithAnotherKey() {
        JwtTokenIssuer otherKey = issuerFor(properties("https://auth.binaydungdung.test",
                "quick-commerce-api", TestKeys.pem(TestKeys.generate(2048))));

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(otherKey)))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("Invalid signature");
        verifyNoInteractions(authenticationService);
    }

    @Test
    void rejectsAnUnsignedToken() {
        String header = base64Url("{\"alg\":\"none\"}");
        String payload = base64Url("{\"iss\":\"https://auth.binaydungdung.test\",\"aud\":\"quick-commerce-api\","
                + "\"sub\":\"" + account.getId() + "\",\"sid\":\"" + sessionId.value() + "\",\"exp\":"
                + NOW.plusSeconds(600).getEpochSecond() + "}");

        assertThatThrownBy(() -> decoderAt(NOW).decode(header + "." + payload + "."))
                .isInstanceOf(BadJwtException.class);
        verifyNoInteractions(authenticationService);
    }

    @Test
    void rejectsATokenWhoseSessionHasEnded() {
        when(authenticationService.isSessionActive(any())).thenReturn(false);

        assertThatThrownBy(() -> decoderAt(NOW).decode(tokenFor(issuer)))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("The session for this token has ended");
    }

    @Test
    void rejectsATokenWithoutAValidSessionId() {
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
    void rejectsATokenWithoutAnExpiry() {
        String noExpiry = Jwts.builder()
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
        var builder = Jwts.builder()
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
        return AccessTokenDecoder.create(PROPERTIES, signingKey(PROPERTIES), clockAt(now), authenticationService);
    }

    private static Clock clockAt(Instant now) {
        return Clock.fixed(now, ZoneOffset.UTC);
    }

    private static JwtProperties properties(String issuer, String audience, String privateKeyPem) {
        return new JwtProperties(issuer, audience, "2026-11-key-1", privateKeyPem,
                Duration.ofMinutes(15), Duration.ofDays(30));
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static JwtSigningKey signingKey(JwtProperties properties) {
        return JwtSigningKey.fromPem(properties.keyId(), properties.privateKey());
    }

    private static JwtTokenIssuer issuerFor(JwtProperties properties) {
        return new JwtTokenIssuer(properties, signingKey(properties), clockAt(NOW));
    }
}