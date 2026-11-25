package com.binaydungdung.quickcommerce.identity.config;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.cache.SessionCacheProperties;
import com.binaydungdung.quickcommerce.identity.cache.SessionStatusCache;
import com.binaydungdung.quickcommerce.identity.ratelimit.AuthRateLimits;
import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimitProperties;
import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimiter;
import com.binaydungdung.quickcommerce.identity.security.AccessTokenClaims;
import com.binaydungdung.quickcommerce.identity.security.AccessTokenDecoder;
import com.binaydungdung.quickcommerce.identity.security.JwtProperties;
import com.binaydungdung.quickcommerce.identity.security.JwtSigningKey;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties({JwtProperties.class, SessionCacheProperties.class, RateLimitProperties.class})
public class IdentityConfiguration {

    /** Read once at startup, so a missing or weak key stops the app before it serves any request. */
    @Bean
    JwtSigningKey jwtSigningKey(JwtProperties properties) {
        return JwtSigningKey.fromPem(properties.keyId(), properties.privateKey());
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

    @Bean
    JwtDecoder accessTokenDecoder(JwtProperties properties, JwtSigningKey signingKey, Clock clock,
                                  AuthenticationService authenticationService) {
        return AccessTokenDecoder.create(properties, signingKey, clock, authenticationService);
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