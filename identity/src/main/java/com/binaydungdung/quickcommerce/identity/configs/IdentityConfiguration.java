package com.binaydungdung.quickcommerce.identity.configs;

import com.binaydungdung.quickcommerce.identity.account.configs.AccountDeletionProperties;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.login.configs.SessionCacheProperties;
import com.binaydungdung.quickcommerce.identity.login.configs.SessionProperties;
import com.binaydungdung.quickcommerce.identity.login.repositories.RefreshTokenRepository;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.login.services.ExpiredSessionCleanup;
import com.binaydungdung.quickcommerce.identity.login.services.SessionStatusCache;
import com.binaydungdung.quickcommerce.identity.otp.configs.OtpProperties;
import com.binaydungdung.quickcommerce.identity.otp.repositories.OtpCodeRepository;
import com.binaydungdung.quickcommerce.identity.otp.services.OtpCodeCleanup;
import com.binaydungdung.quickcommerce.identity.otp.services.OtpCodes;
import com.binaydungdung.quickcommerce.identity.otp.services.OtpHasher;
import com.binaydungdung.quickcommerce.identity.passwordreset.configs.PasswordResetProperties;
import com.binaydungdung.quickcommerce.identity.passwordreset.repositories.PasswordResetRepository;
import com.binaydungdung.quickcommerce.identity.passwordreset.services.PasswordResetCleanup;
import com.binaydungdung.quickcommerce.identity.ratelimit.configs.RateLimitProperties;
import com.binaydungdung.quickcommerce.identity.ratelimit.services.AuthRateLimits;
import com.binaydungdung.quickcommerce.identity.registration.configs.RegistrationProperties;
import com.binaydungdung.quickcommerce.identity.registration.repositories.PendingRegistrationRepository;
import com.binaydungdung.quickcommerce.identity.registration.services.PendingRegistrationCleanup;
import com.binaydungdung.quickcommerce.identity.token.configs.JwtProperties;
import com.binaydungdung.quickcommerce.identity.token.models.JwtSigningKey;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenClaims;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenDecoder;
import com.binaydungdung.quickcommerce.identity.token.services.JwtSigningKeys;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.time.Clock;
import java.util.List;

@Configuration
@EnableConfigurationProperties({
    JwtProperties.class,
    SessionCacheProperties.class,
    RateLimitProperties.class,
    SessionProperties.class,
    RegistrationProperties.class,
    PasswordResetProperties.class,
    OtpProperties.class,
    AccountDeletionProperties.class
})
public class IdentityConfiguration {

    /**
     * Read once at startup, so a missing or weak key stops the app before it serves any request. A replaced key is kept
     * until every token it signed has expired, including the clock skew the decoder allows.
     */
    @Bean
    JwtSigningKeys jwtSigningKeys(JwtProperties properties, Clock clock) {
        List<JwtSigningKey> keys = properties.signingKeys().stream()
                .map(key -> JwtSigningKey.fromPem(key.keyId(), key.privateKey(), key.activeFrom()))
                .toList();
        return new JwtSigningKeys(keys, properties.accessTokenTtl().plus(AccessTokenDecoder.CLOCK_SKEW), clock);
    }

    /** An "ended" entry must outlive every access token of the session, including the clock skew the decoder allows. */
    @Bean
    SessionStatusCache sessionStatusCache(StringRedisTemplate redis, SessionCacheProperties cache, JwtProperties jwt,
                                          Clock clock) {
        return new SessionStatusCache(redis, cache.activeTtl(), jwt.accessTokenTtl().plus(AccessTokenDecoder.CLOCK_SKEW),
                cache.pauseAfterFailure(), clock);
    }

    @Bean
    AuthRateLimits authRateLimits(StringRedisTemplate redis, RateLimitProperties limits, Clock clock) {
        return new AuthRateLimits(new RateLimiter(redis, limits.pauseAfterFailure(), clock), limits);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    ExpiredSessionCleanup expiredSessionCleanup(SessionRepository sessions, RefreshTokenRepository refreshTokens,
                                                SessionProperties properties, Clock clock) {
        return new ExpiredSessionCleanup(sessions, refreshTokens, properties.cleanup().keepFor(),
                        properties.cleanup().batchSize(), clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    PendingRegistrationCleanup pendingRegistrationCleanup(
        PendingRegistrationRepository pendingRegistrations,
        RegistrationProperties properties, Clock clock
    ) {
        return new PendingRegistrationCleanup(pendingRegistrations, properties.cleanup().keepFor(),
            properties.cleanup().batchSize(), clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    PasswordResetCleanup passwordResetCleanup(PasswordResetRepository passwordResets,
                                              PasswordResetProperties properties, Clock clock) {
        return new PasswordResetCleanup(passwordResets, properties.cleanup().keepFor(),
                properties.cleanup().batchSize(), clock);
    }

    @Bean
    OtpCodes otpCodes(OtpCodeRepository codes, OtpProperties properties, Clock clock) {
        return new OtpCodes(codes, new OtpHasher(properties.secret()), clock, properties);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    OtpCodeCleanup otpCodeCleanup(OtpCodeRepository codes, OtpProperties properties, Clock clock) {
        return new OtpCodeCleanup(codes, properties.cleanup().keepFor(), properties.cleanup().batchSize(), clock);
    }

    @Bean
    JwtDecoder accessTokenDecoder(JwtProperties properties, JwtSigningKeys signingKeys, Clock clock,
                                        AuthenticationService authenticationService) {
        return AccessTokenDecoder.create(properties, signingKeys, clock, authenticationService);
    }

    /** Turns the token's "roles" claim into authorities such as ROLE_CUSTOMER. The caller's name is the account id. */
    @Bean
    JwtAuthenticationConverter accessTokenAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(AccessTokenClaims.ROLES);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}