package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.ratelimit.AuthRateLimits;
import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimiter.Decision;
import com.binaydungdung.quickcommerce.identity.security.AccessTokenClaims;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Register, login and refresh are open to anyone, so each is rate limited before it reaches the service. Logout and
 * logout-all need the caller's access token and act on the account and session named in it, never on ids sent in the
 * body. The caller's IP is the request's remote address, which the server sets from X-Forwarded-For only when the
 * request came through a trusted proxy.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Register, log in, refresh tokens and log out")
public class AuthController {

    private final AuthenticationService authenticationService;
    private final AuthRateLimits rateLimits;

    public AuthController(AuthenticationService authenticationService, AuthRateLimits rateLimits) {
        this.authenticationService = authenticationService;
        this.rateLimits = rateLimits;
    }

    @PostMapping("/register")
    @Operation(summary = "Register a customer account",
        description = "Creates the account and starts a session on this device. Rate limited per IP and per email.")
    @SecurityRequirements
    @ApiResponse(responseCode = "201", description = "Account created and logged in",
        content = @Content(schema = @Schema(implementation = TokenResponse.class)))
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED, MALFORMED_REQUEST or WEAK_PASSWORD",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "EMAIL_ALREADY_REGISTERED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        return ifAllowed(rateLimits.register(http.getRemoteAddr(), request.email()),
                () -> respond(authenticationService.register(request.toCommand(clientInfo(http))), HttpStatus.CREATED));
    }

    @PostMapping("/login")
    @Operation(summary = "Log in with email and password",
        description = """
            Starts a new session for this device. An account has a cap on active sessions (10 by \
            default); logging in on one more device ends the session used least recently. Rate limited \
            per IP and per email.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Logged in",
        content = @Content(schema = @Schema(implementation = TokenResponse.class)))
    @ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS: wrong password or unknown email",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "ACCOUNT_LOCKED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return ifAllowed(rateLimits.login(http.getRemoteAddr(), request.email()),
                () -> respond(authenticationService.login(request.toCommand(clientInfo(http))), HttpStatus.OK));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Swap a refresh token for a new token pair",
        description = """
            The refresh token sent stops working. Sending an old refresh token again ends the whole \
            session, so every token of that device must log in again. Rate limited per IP.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "New access and refresh tokens",
        content = @Content(schema = @Schema(implementation = TokenResponse.class)))
    @ApiResponse(responseCode = "401", description = "INVALID_REFRESH_TOKEN: unknown, expired, reused or logged out",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        return ifAllowed(rateLimits.refresh(http.getRemoteAddr()),
                () -> respond(authenticationService.refresh(request.toCommand()), HttpStatus.OK));
    }

    /** Ends only the session this access token belongs to, so other devices stay logged in. */
    @PostMapping("/logout")
    @Operation(summary = "Log out this device",
        description = "Ends the session of the access token used. Other devices stay logged in.")
    @ApiResponse(responseCode = "204", description = "Logged out")
    public ResponseEntity<Void> logout(JwtAuthenticationToken authentication) {
        Jwt token = authentication.getToken();
        authenticationService.logout(accountId(token),
                new SessionId(UUID.fromString(token.getClaimAsString(AccessTokenClaims.SESSION_ID))));
        return ResponseEntity.noContent().build();
    }

    /** Ends every session of the caller's account, including this one. */
    @PostMapping("/logout-all")
    @Operation(summary = "Log out every device",
        description = "Ends every session of the caller's account, including this one.")
    @ApiResponse(responseCode = "204", description = "Logged out everywhere")
    public ResponseEntity<Void> logoutAll(JwtAuthenticationToken authentication) {
        authenticationService.revokeAllSessions(accountId(authentication.getToken()));
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<?> ifAllowed(Decision decision, Supplier<ResponseEntity<?>> action) {
        return decision.allowed() ? action.get() : AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
    }

    private static ResponseEntity<?> respond(Result<TokenPair, AuthenticationFailure> result, HttpStatus successStatus) {
        return result.<ResponseEntity<?>>fold(
                tokens -> ResponseEntity.status(successStatus).body(TokenResponse.from(tokens)),
                AuthenticationFailureResponses::of);
    }

    private static AccountId accountId(Jwt token) {
        return new AccountId(UUID.fromString(token.getSubject()));
    }

    private static ClientInfo clientInfo(HttpServletRequest http) {
        return new ClientInfo(http.getHeader(HttpHeaders.USER_AGENT), http.getRemoteAddr());
    }
}