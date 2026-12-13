package com.binaydungdung.quickcommerce.identity.token.services;

/** Names of the claims we add to an access token, next to the standard ones such as sub and exp. */
public final class AccessTokenClaims {

    public static final String SESSION_ID = "sid";
    public static final String EMAIL = "email";
    public static final String ROLES = "roles";

    private AccessTokenClaims() {
    }
}