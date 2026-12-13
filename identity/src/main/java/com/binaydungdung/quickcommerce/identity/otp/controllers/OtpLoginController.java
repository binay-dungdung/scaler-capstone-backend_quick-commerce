package com.binaydungdung.quickcommerce.identity.otp.controllers;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginService;
import com.binaydungdung.quickcommerce.identity.login.controllers.AuthenticationFailureResponses;
import com.binaydungdung.quickcommerce.identity.login.dtos.TokenResponse;
import com.binaydungdung.quickcommerce.identity.otp.dtos.CodeSentResponse;
import com.binaydungdung.quickcommerce.identity.otp.dtos.OtpLoginRequest;
import com.binaydungdung.quickcommerce.identity.otp.dtos.SendCodeRequest;
import com.binaydungdung.quickcommerce.identity.ratelimit.services.AuthRateLimits;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter.Decision;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Both endpoints are open to anyone, so each is rate limited per IP and per number before it reaches the service.
 * The limits for sending codes are shared with adding a number, so the two flows together cannot flood one phone.
 */
@RestController
@Tag(name = "Authentication")
public class OtpLoginController {

    public static final String SEND_PATH = "/api/v1/auth/otp";
    public static final String LOGIN_PATH = "/api/v1/auth/otp/login";

    private final OtpLoginService otpLoginService;
    private final AuthRateLimits rateLimits;

    public OtpLoginController(OtpLoginService otpLoginService, AuthRateLimits rateLimits) {
        this.otpLoginService = otpLoginService;
        this.rateLimits = rateLimits;
    }

    @PostMapping(SEND_PATH)
    @Operation(summary = "Send a login code by SMS",
        description = """
            Sends a six digit code to the number, which logs in to the account that holds the number or signs up \
            a new one. The answer is the same whether or not the number has an account. Asking again \
            ends the earlier code, so only the newest works; asking again sooner than askAgainAfterSeconds, or \
            more than 5 times in an hour, sends nothing and the earlier code keeps working. Rate limited per IP \
            and per number.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "202", description = "Accepted; an SMS goes to the number")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED, MALFORMED_REQUEST or COUNTRY_NOT_SUPPORTED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> sendCode(@Valid @RequestBody SendCodeRequest request, HttpServletRequest http) {
        Decision decision = rateLimits.sendCode(http.getRemoteAddr(), request.number());
        if (!decision.allowed()) {
            return AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
        }
        return otpLoginService.sendLoginCode(request.number()).<ResponseEntity<?>>fold(
                sent -> ResponseEntity.accepted().body(CodeSentResponse.of(sent)),
                AuthenticationFailureResponses::of);
    }

    @PostMapping(LOGIN_PATH)
    @Operation(summary = "Log in or sign up with the code from the SMS",
        description = """
            If an account holds the number, starts a new session there for this device, like logging in with a \
            password, and answers 200. If none does, creates an account with the displayName, no email and no \
            password, and answers 201; without a displayName the right code gets DISPLAY_NAME_REQUIRED and keeps \
            working, so send it again with one. A code works once, until it expires, and stops working after 5 \
            wrong tries; then ask for a new one. Rate limited per IP and per number.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Logged in",
        content = @Content(schema = @Schema(implementation = TokenResponse.class)))
    @ApiResponse(responseCode = "201", description = "Signed up and logged in",
        content = @Content(schema = @Schema(implementation = TokenResponse.class)))
    @ApiResponse(responseCode = "400",
        description = "VALIDATION_FAILED, MALFORMED_REQUEST, INVALID_CODE (wrong, used, replaced or expired code) "
            + "or DISPLAY_NAME_REQUIRED (right code, no account has the number, no displayName)",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "ACCOUNT_LOCKED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> login(@Valid @RequestBody OtpLoginRequest request, HttpServletRequest http) {
        Decision decision = rateLimits.checkCode(http.getRemoteAddr(), request.number());
        if (!decision.allowed()) {
            return AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
        }
        ClientInfo client = new ClientInfo(http.getHeader(HttpHeaders.USER_AGENT), http.getRemoteAddr());
        return otpLoginService.loginWithCode(request.toCommand(client)).<ResponseEntity<?>>fold(
                login -> ResponseEntity.status(login.signedUp() ? HttpStatus.CREATED : HttpStatus.OK)
                        .body(TokenResponse.from(login.tokens())),
                AuthenticationFailureResponses::of);
    }
}
