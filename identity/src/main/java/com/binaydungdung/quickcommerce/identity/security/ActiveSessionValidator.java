package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * Rejects a token whose session was ended by logout or by revoking all sessions. This is what makes logout
 * take effect at once for one device, instead of when the access token expires.
 */
final class ActiveSessionValidator implements OAuth2TokenValidator<Jwt> {

    static final String SESSION_CLAIM = "sid";

    private static final OAuth2Error MISSING_SESSION =
            new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The token has no valid session id", null);
    private static final OAuth2Error SESSION_ENDED =
            new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The session for this token has ended", null);

    private final AuthenticationService authenticationService;

    ActiveSessionValidator(AuthenticationService authenticationService) {
        this.authenticationService = authenticationService;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        String sid = jwt.getClaimAsString(SESSION_CLAIM);
        if (sid == null) {
            return OAuth2TokenValidatorResult.failure(MISSING_SESSION);
        }
        UUID sessionId;
        try {
            sessionId = UUID.fromString(sid);
        } catch (IllegalArgumentException e) {
            return OAuth2TokenValidatorResult.failure(MISSING_SESSION);
        }
        return authenticationService.isSessionActive(new SessionId(sessionId))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(SESSION_ENDED);
    }
}