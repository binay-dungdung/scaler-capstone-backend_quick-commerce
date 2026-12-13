package com.binaydungdung.quickcommerce.identity.passwordreset.controllers;

import com.binaydungdung.quickcommerce.identity.api.passwordreset.PasswordResetService;
import com.binaydungdung.quickcommerce.identity.login.controllers.AuthenticationFailureResponses;
import com.binaydungdung.quickcommerce.identity.passwordreset.dtos.ConfirmPasswordResetRequest;
import com.binaydungdung.quickcommerce.identity.passwordreset.dtos.PasswordResetRequest;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Both endpoints are open to anyone, so each is rate limited before it reaches the service, like register. */
@RestController
@RequestMapping("/api/v1/auth/password-reset")
@Tag(name = "Authentication")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;
    private final AuthRateLimits rateLimits;

    public PasswordResetController(PasswordResetService passwordResetService, AuthRateLimits rateLimits) {
        this.passwordResetService = passwordResetService;
        this.rateLimits = rateLimits;
    }

    @PostMapping
    @Operation(summary = "Ask for a password reset link",
        description = """
            Emails a link that sets a new password. The answer is the same whether or not the email has an \
            account, so it cannot be used to find out who has one; an email without an account, or with a \
            locked one, gets a note saying so instead of a link. Asking again replaces the earlier link, so \
            only the newest one works. Rate limited per IP and per email.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "202", description = "Accepted; an email goes to the address", content = @Content)
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> requestReset(@Valid @RequestBody PasswordResetRequest request, HttpServletRequest http) {
        Decision decision = rateLimits.passwordReset(http.getRemoteAddr(), request.email());
        if (!decision.allowed()) {
            return AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
        }
        passwordResetService.requestPasswordReset(request.toCommand());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/confirm")
    @Operation(summary = "Set a new password with the emailed link",
        description = """
            Sets the new password and logs the account out on every device, including the one that asked. \
            Log in with the new password afterwards. A link works once and only until it expires. A password \
            that breaks the rules does not use up the link. Rate limited per IP.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "204", description = "Password changed; every session ended")
    @ApiResponse(responseCode = "400",
        description = "VALIDATION_FAILED, MALFORMED_REQUEST, WEAK_PASSWORD or INVALID_PASSWORD_RESET_LINK",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "ACCOUNT_LOCKED: the account was locked after the link was sent",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> resetPassword(@Valid @RequestBody ConfirmPasswordResetRequest request,
                                           HttpServletRequest http) {
        Decision decision = rateLimits.confirmPasswordReset(http.getRemoteAddr());
        if (!decision.allowed()) {
            return AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
        }
        return passwordResetService.resetPassword(request.toCommand()).<ResponseEntity<?>>fold(
                changed -> ResponseEntity.noContent().build(),
                AuthenticationFailureResponses::of);
    }
}