package com.binaydungdung.quickcommerce.identity.token.configs;

import com.binaydungdung.quickcommerce.identity.login.configs.SessionCacheProperties;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.login.services.SessionCheck;
import com.binaydungdung.quickcommerce.identity.login.services.SessionStatusCache;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenClaims;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenDecoder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.time.Clock;

/**
 * Access token checks for a server that is not the identity server, such as the search or tracking server: the same
 * checks as {@link com.binaydungdung.quickcommerce.identity.configs.IdentityConfiguration}, with keys from the
 * identity server's public key set and the same session check through Redis and the sessions table. Such a server
 * imports this class; it has no {@code @Configuration} on purpose, so the identity server, which scans every
 * package, does not pick it up next to its own decoder.
 */
@EnableConfigurationProperties({TokenCheckProperties.class, SessionCacheProperties.class})
public class TokenCheckConfiguration {

    /** An "ended" entry must outlive every access token of the session, as on the identity server. */
    @Bean
    SessionStatusCache sessionStatusCache(StringRedisTemplate redis, SessionCacheProperties cache,
                                          TokenCheckProperties tokens, Clock clock) {
        return new SessionStatusCache(redis, cache.activeTtl(),
                tokens.accessTokenTtl().plus(AccessTokenDecoder.CLOCK_SKEW), cache.pauseAfterFailure(), clock);
    }

    @Bean
    SessionCheck sessionCheck(SessionRepository sessions, SessionStatusCache cache) {
        return new SessionCheck(sessions, cache);
    }

    @Bean
    JwtDecoder accessTokenDecoder(TokenCheckProperties properties, Clock clock, SessionCheck sessionCheck) {
        return AccessTokenDecoder.fromKeySet(properties, clock, sessionCheck);
    }

    /** Turns the token's "roles" claim into authorities such as ROLE_CUSTOMER. The caller's name is the account id. */
    @Bean
    JwtAuthenticationConverter accessTokenAuthenticationConverter() {
        return AccessTokenClaims.authenticationConverter();
    }
}
