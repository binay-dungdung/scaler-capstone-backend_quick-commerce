package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.login.services.SessionCheck;
import com.binaydungdung.quickcommerce.identity.testing.TestAccessTokens;
import com.binaydungdung.quickcommerce.identity.token.configs.TokenCheckProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The decoder of the search and tracking servers, which reads the identity server's public keys over HTTP. */
class AccessTokenKeySetDecoderTest {

    private final SessionCheck sessionCheck = mock(SessionCheck.class);
    private final UUID accountId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    @Test
    void decodeWhenSignedByIdentityServerForActiveSessionShouldAccept() {
        when(sessionCheck.isActive(sessionId)).thenReturn(true);

        Jwt jwt = decoder(TestAccessTokens.ISSUER)
                .decode(TestAccessTokens.token(accountId, sessionId, "RIDER"));

        assertThat(jwt.getSubject()).isEqualTo(accountId.toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("RIDER");
    }

    @Test
    void decodeWhenSessionEndedShouldReject() {
        when(sessionCheck.isActive(sessionId)).thenReturn(false);
        JwtDecoder decoder = decoder(TestAccessTokens.ISSUER);
        String token = TestAccessTokens.token(accountId, sessionId, "RIDER");

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void decodeWhenIssuerDiffersShouldRejectWithoutCheckingSession() {
        JwtDecoder decoder = decoder("https://auth.binaydungdung.example");
        String token = TestAccessTokens.token(accountId, sessionId, "RIDER");

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
        verifyNoInteractions(sessionCheck);
    }

    @Test
    void decodeWhenSignedWithKeyNotInKeySetShouldReject() throws JOSEException {
        when(sessionCheck.isActive(any())).thenReturn(true);
        JwtDecoder decoder = decoder(TestAccessTokens.ISSUER);
        String token = signedWithOwnKey(TestAccessTokens.KEY_ID);

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
        String unknownKeyId = signedWithOwnKey("someone-elses-key");
        assertThatThrownBy(() -> decoder.decode(unknownKeyId)).isInstanceOf(JwtException.class);
    }

    private JwtDecoder decoder(String issuer) {
        TokenCheckProperties properties = new TokenCheckProperties(TestAccessTokens.keySetUri(), issuer,
                TestAccessTokens.AUDIENCE, null, null, null);
        return AccessTokenDecoder.fromKeySet(properties, Clock.systemUTC(), sessionCheck);
    }

    private String signedWithOwnKey(String keyId) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(TestAccessTokens.ISSUER)
                .audience(TestAccessTokens.AUDIENCE)
                .subject(accountId.toString())
                .claim("sid", sessionId.toString())
                .claim("roles", List.of("PLATFORM_ADMIN"))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(15))))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keyId).build(), claims);
        jwt.sign(new RSASSASigner(new RSAKeyGenerator(2048).keyID(keyId).generate()));
        return jwt.serialize();
    }
}
