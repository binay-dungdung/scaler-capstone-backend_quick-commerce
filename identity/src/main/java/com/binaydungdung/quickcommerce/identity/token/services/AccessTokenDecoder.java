package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.token.configs.JwtProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Builds the decoder that checks the bearer token on every request. A token passes only if its {@code kid}
 * header names one of our published keys and it is signed with that key using RS256, was issued by us for
 * this API, has a subject and an expiry, is inside its validity window, and its session has not been ended.
 * The session check runs last, so a token that fails the cheaper checks never causes a database lookup.
 */
public final class AccessTokenDecoder {

    public static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    private AccessTokenDecoder() {
    }

    public static JwtDecoder create(JwtProperties properties, JwtSigningKeys signingKeys, Clock clock,
                                    AuthenticationService authenticationService) {
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(signatureCheck(signingKeys));

        OAuth2TokenValidator<Jwt> tokenChecks = new DelegatingOAuth2TokenValidator<>(
            timestamps(clock),
            new JwtIssuerValidator(properties.issuer()),
            new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                    audience -> audience != null && audience.contains(properties.audience())),
            new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
            new JwtClaimValidator<String>(JwtClaimNames.SUB, subject -> subject != null && !subject.isBlank()));
        OAuth2TokenValidator<Jwt> sessionCheck = new ActiveSessionValidator(authenticationService);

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
    private static DefaultJWTProcessor<SecurityContext> signatureCheck(JwtSigningKeys signingKeys) {
        JWKSource<SecurityContext> publishedKeys = (selector, context) -> {
            Set<String> keyIds = selector.getMatcher().getKeyIDs();
                return keyIds == null || keyIds.isEmpty() ? List.of() : selector.select(signingKeys.publicKeySet());
            };
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, publishedKeys));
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