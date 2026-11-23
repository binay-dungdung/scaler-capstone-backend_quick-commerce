package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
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

/**
 * Builds the decoder that checks the bearer token on every request. A token passes only if it is signed
 * with our key using RS256, was issued by us for this API, has a subject and an expiry, is inside its
 * validity window, and its session has not been ended. The session check runs last, so a token that
 * fails the cheaper checks never causes a database lookup.
 */
public final class AccessTokenDecoder {

    static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    private AccessTokenDecoder() {
    }

    public static JwtDecoder create(JwtProperties properties, Clock clock, AuthenticationService authenticationService) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withPublicKey(JwtSigningKey.fromPem(properties.keyId(), properties.privateKey()).publicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();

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

    private static JwtTimestampValidator timestamps(Clock clock) {
        JwtTimestampValidator validator = new JwtTimestampValidator(CLOCK_SKEW);
        validator.setClock(clock);
        return validator;
    }
}