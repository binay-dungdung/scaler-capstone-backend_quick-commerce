package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.login.services.SessionCheck;
import com.binaydungdung.quickcommerce.identity.token.configs.JwtProperties;
import com.binaydungdung.quickcommerce.identity.token.configs.TokenCheckProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.net.MalformedURLException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Builds the decoder that checks the bearer token on every request. A token passes only if its {@code kid}
 * header names one of our published keys and it is signed with that key using RS256, was issued by us for
 * this API, has a subject and an expiry, is inside its validity window, and its session has not been ended.
 * The session check runs last, so a token that fails the cheaper checks never causes a database lookup.
 *
 * <p>The identity server checks signatures with its own keys. Every other server fetches the public keys from the
 * identity server's key set and keeps them for as long as the key set may be cached, so it never holds a private key.
 */
public final class AccessTokenDecoder {

    public static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    /** How long another server keeps using the keys it has while the identity server's key set cannot be fetched. */
    static final Duration KEY_SET_OUTAGE_TOLERANCE = JwtSigningKeys.KEY_SET_CACHE_TIME;
    /** How long a key set fetch may wait for a refresh started by another request. */
    static final Duration KEY_SET_REFRESH_WAIT = Duration.ofSeconds(5);

    private AccessTokenDecoder() {
    }

    /** For the identity server, which holds the signing keys. */
    public static JwtDecoder create(JwtProperties properties, JwtSigningKeys signingKeys, Clock clock,
                                    AuthenticationService authenticationService) {
        JWKSource<SecurityContext> publishedKeys = (selector, context) -> selector.select(signingKeys.publicKeySet());
        return create(publishedKeys, properties.issuer(), properties.audience(), clock,
                authenticationService::isSessionActive);
    }

    /** For every other server: the keys come from the identity server's public key set. */
    public static JwtDecoder fromKeySet(TokenCheckProperties properties, Clock clock, SessionCheck sessionCheck) {
        DefaultResourceRetriever retriever = new DefaultResourceRetriever(
                (int) properties.keySetConnectTimeout().toMillis(), (int) properties.keySetReadTimeout().toMillis());
        JWKSource<SecurityContext> keySet;
        try {
            keySet = JWKSourceBuilder.create(URI.create(properties.keySetUri()).toURL(), retriever)
                    .cache(JwtSigningKeys.KEY_SET_CACHE_TIME.toMillis(), KEY_SET_REFRESH_WAIT.toMillis())
                    .outageTolerant(KEY_SET_OUTAGE_TOLERANCE.toMillis())
                    .build();
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("identity.token-check.key-set-uri is not a valid URL", e);
        }
        return create(keySet, properties.issuer(), properties.audience(), clock,
                sessionId -> sessionCheck.isActive(sessionId.value()));
    }

    private static JwtDecoder create(JWKSource<SecurityContext> keys, String issuer, String audience, Clock clock,
                                     Predicate<SessionId> sessionActive) {
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(signatureCheck(keys));

        OAuth2TokenValidator<Jwt> tokenChecks = new DelegatingOAuth2TokenValidator<>(
            timestamps(clock),
            new JwtIssuerValidator(issuer),
            new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                    audienceClaim -> audienceClaim != null && audienceClaim.contains(audience)),
            new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
            new JwtClaimValidator<String>(JwtClaimNames.SUB, subject -> subject != null && !subject.isBlank()));
        OAuth2TokenValidator<Jwt> sessionCheck = new ActiveSessionValidator(sessionActive);

        decoder.setJwtValidator(jwt -> {
            OAuth2TokenValidatorResult result = tokenChecks.validate(jwt);
            return result.hasErrors() ? result : sessionCheck.validate(jwt);
        });
        return decoder;
    }

    /**
     * Picks the key by the token's {@code kid}, so a token signed with a key we have dropped, or with no key id at
     * all, is rejected. Times and claims are left to the validators above, which use our clock.
     */
    private static DefaultJWTProcessor<SecurityContext> signatureCheck(JWKSource<SecurityContext> keys) {
        JWKSource<SecurityContext> byKeyIdOnly = (selector, context) -> {
            Set<String> keyIds = selector.getMatcher().getKeyIDs();
            return keyIds == null || keyIds.isEmpty() ? List.of() : keys.get(selector, context);
        };
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, byKeyIdOnly));
        processor.setJWTClaimsSetVerifier((claims, context) -> {
            // No-op: claim checks are done by the validators above, which use our clock. This is just to satisfy Nimbus.
        });
        return processor;
    }

    private static JwtTimestampValidator timestamps(Clock clock) {
        JwtTimestampValidator validator = new JwtTimestampValidator(CLOCK_SKEW);
        validator.setClock(clock);
        return validator;
    }
}
