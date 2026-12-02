package com.binaydungdung.quickcommerce.identity.config;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.cache.SessionCacheProperties;
import com.binaydungdung.quickcommerce.identity.cache.SessionStatusCache;
import com.binaydungdung.quickcommerce.identity.email.*;
import com.binaydungdung.quickcommerce.identity.passwordreset.PasswordResetCleanup;
import com.binaydungdung.quickcommerce.identity.passwordreset.PasswordResetProperties;
import com.binaydungdung.quickcommerce.identity.ratelimit.AuthRateLimits;
import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimitProperties;
import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimiter;
import com.binaydungdung.quickcommerce.identity.registration.PendingRegistrationCleanup;
import com.binaydungdung.quickcommerce.identity.registration.RegistrationProperties;
import com.binaydungdung.quickcommerce.identity.repository.*;
import com.binaydungdung.quickcommerce.identity.security.*;
import com.binaydungdung.quickcommerce.identity.session.ExpiredSessionCleanup;
import com.binaydungdung.quickcommerce.identity.session.SessionProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

@Configuration
@EnableConfigurationProperties({
    JwtProperties.class,
    SessionCacheProperties.class,
    RateLimitProperties.class,
    SessionProperties.class,
    RegistrationProperties.class,
    PasswordResetProperties.class,
    EmailProperties.class,
    EmailOutboxProperties.class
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

    /**
     * Logs emails unless identity.email.sender is smtp. Spring Boot builds the JavaMailSender from spring.mail, and
     * without a host it would connect to localhost, so smtp without spring.mail.host stops the app at startup.
     */
    @Bean
    EmailSender emailSender(EmailProperties properties, Optional<JavaMailSenderImpl> mailSender, Clock clock) {
        return switch (properties.sender()) {
            case LOG -> new LoggingEmailSender();
            case SMTP -> new SmtpEmailSender(
                    mailSender.filter(sender -> StringUtils.hasText(sender.getHost()))
                            .orElseThrow(() -> new IllegalStateException(
                                    "identity.email.sender is smtp, so spring.mail.host must be set")),
                    properties.fromAddress(), clock);
        };
    }

    @Bean
    EmailOutbox emailOutbox(OutboxEmailRepository outbox, Clock clock) {
        return new EmailOutbox(outbox, clock);
    }

    @Bean
    EmailOutboxSender emailOutboxSender(OutboxEmailRepository outbox, EmailSender emailSender,
                                        PlatformTransactionManager transactionManager,
                                        EmailOutboxProperties properties, MeterRegistry meters, Clock clock) {
        return new EmailOutboxSender(outbox, emailSender, new TransactionTemplate(transactionManager),
            properties, meters, clock);
    }

    /** Checks on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    EmailOutboxBacklog emailOutboxBacklog(OutboxEmailRepository outbox, MeterRegistry meters, Clock clock) {
        return new EmailOutboxBacklog(outbox, meters, clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    EmailOutboxCleanup emailOutboxCleanup(OutboxEmailRepository outbox, EmailOutboxProperties properties, Clock clock) {
        return new EmailOutboxCleanup(outbox, properties.cleanup().keepFor(), properties.cleanup().batchSize(), clock);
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