package com.binaydungdung.quickcommerce.identity.config;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.security.AccessTokenClaims;
import com.binaydungdung.quickcommerce.identity.security.AccessTokenDecoder;
import com.binaydungdung.quickcommerce.identity.security.JwtProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class IdentityConfiguration {

    @Bean
    JwtDecoder accessTokenDecoder(JwtProperties properties, Clock clock, AuthenticationService authenticationService) {
        return AccessTokenDecoder.create(properties, clock, authenticationService);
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