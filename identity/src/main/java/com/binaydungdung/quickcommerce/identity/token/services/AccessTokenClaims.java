package com.binaydungdung.quickcommerce.identity.token.services;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/** Names of the claims we add to an access token, next to the standard ones such as sub and exp. */
public final class AccessTokenClaims {

    public static final String SESSION_ID = "sid";
    public static final String EMAIL = "email";
    public static final String ROLES = "roles";

    private AccessTokenClaims() {
    }

    /** Turns the "roles" claim into authorities such as ROLE_CUSTOMER. The caller's name is the account id. */
    public static JwtAuthenticationConverter authenticationConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(ROLES);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
