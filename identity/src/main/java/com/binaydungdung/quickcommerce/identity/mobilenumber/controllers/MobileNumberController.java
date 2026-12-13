package com.binaydungdung.quickcommerce.identity.mobilenumber.controllers;

import com.binaydungdung.quickcommerce.identity.account.controllers.AccountController;
import com.binaydungdung.quickcommerce.identity.account.dtos.MyAccountResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.MobileNumberService;
import com.binaydungdung.quickcommerce.identity.login.controllers.AuthenticationFailureResponses;
import com.binaydungdung.quickcommerce.identity.mobilenumber.dtos.VerifyMobileNumberRequest;
import com.binaydungdung.quickcommerce.identity.otp.dtos.CodeSentResponse;
import com.binaydungdung.quickcommerce.identity.otp.dtos.SendCodeRequest;
import com.binaydungdung.quickcommerce.identity.ratelimit.services.AuthRateLimits;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter.Decision;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * For any signed-in account, which acts only on its own number. Sending and checking codes share the rate limits of
 * OTP login, so the two flows together cannot flood one phone with SMS.
 */
@RestController
@Tag(name = "Accounts")
public class MobileNumberController {

    public static final String PATH = AccountController.ME_PATH + "/mobile-number";
    public static final String CODE_PATH = PATH + "/code";

    private final MobileNumberService mobileNumberService;
    private final AuthRateLimits rateLimits;

    public MobileNumberController(MobileNumberService mobileNumberService, AuthRateLimits rateLimits) {
        this.mobileNumberService = mobileNumberService;
        this.rateLimits = rateLimits;
    }

    @PostMapping(CODE_PATH)
    @Operation(summary = "Send a code to a mobile number to add it",
        description = """
            Sends a six digit code to the number by SMS. Typing it in with the next endpoint adds the number to \
            the account. Asking again ends the earlier code; asking again sooner than askAgainAfterSeconds, or \
            more than 5 times in an hour, sends nothing and the earlier code keeps working. Rate limited per IP \
            and per number.""")
    @ApiResponse(responseCode = "202", description = "Accepted; an SMS goes to the number")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED, MALFORMED_REQUEST or COUNTRY_NOT_SUPPORTED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> sendCode(@Valid @RequestBody SendCodeRequest request, Principal principal,
                                      HttpServletRequest http) {
        Decision decision = rateLimits.sendCode(http.getRemoteAddr(), request.number());
        if (!decision.allowed()) {
            return AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
        }
        return mobileNumberService.sendVerificationCode(accountId(principal), request.number())
                .<ResponseEntity<?>>fold(sent -> ResponseEntity.accepted().body(CodeSentResponse.of(sent)),
                        AuthenticationFailureResponses::of);
    }

    @PutMapping(PATH)
    @Operation(summary = "Add the mobile number with the code from the SMS",
        description = """
            Saves the number as the account's verified number, replacing any earlier one, and emails the \
            account. If another account had the number, it moves here and that account gets an email, because \
            whoever has the phone now has proved it; but a number that signed up its own account (no email) stays \
            there. A code works once, until it expires, and stops working after 5 wrong tries. Rate limited per IP \
            and per number.""")
    @ApiResponse(responseCode = "200", description = "The account with its new number")
    @ApiResponse(responseCode = "409", description = "MOBILE_NUMBER_HAS_ITS_OWN_ACCOUNT",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "400",
        description = "VALIDATION_FAILED, MALFORMED_REQUEST or INVALID_CODE: wrong, used, replaced or expired code, "
            + "or one sent to another number",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS",
        headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before trying again",
            schema = @Schema(type = "integer")),
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> verify(@Valid @RequestBody VerifyMobileNumberRequest request, Principal principal,
                                    HttpServletRequest http) {
        Decision decision = rateLimits.checkCode(http.getRemoteAddr(), request.number());
        if (!decision.allowed()) {
            return AuthenticationFailureResponses.tooManyAttempts(decision.retryAfter());
        }
        return mobileNumberService.verifyMobileNumber(request.toCommand(accountId(principal))).<ResponseEntity<?>>fold(
                account -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MyAccountResponse.of(account)),
                AuthenticationFailureResponses::of);
    }

    @DeleteMapping(PATH)
    @Operation(summary = "Remove the mobile number",
        description = "OTP login stops working for the account, and the account gets an email. Removing when there "
            + "is no number does nothing. An account with no email and password keeps its number.")
    @ApiResponse(responseCode = "204", description = "Removed, or there was no number")
    @ApiResponse(responseCode = "409", description = "MOBILE_NUMBER_NEEDED_TO_LOG_IN",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> remove(Principal principal) {
        return mobileNumberService.removeMobileNumber(accountId(principal)).<ResponseEntity<?>>fold(
                removed -> ResponseEntity.noContent().build(), AuthenticationFailureResponses::of);
    }

    private static AccountId accountId(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }
}
