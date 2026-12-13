package com.binaydungdung.quickcommerce.identity.login.controllers;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.time.Duration;

/**
 * Turns a failed registration, login or refresh into an RFC 9457 problem response with a stable "code" that clients can switch on.
 * Wrong password and unknown email share one response so the API does not reveal which emails have accounts.
 * A reused refresh token gets the same response as an invalid one: in both cases the client must log in again, and the
 * details go to the log for monitoring instead.
 * A wrong OTP code is 400, not 401, also when the caller is signed in to add a number, because apps answer 401
 * by refreshing their access token, and a refresh cannot fix a wrong code.
 * A rate-limited request gets one 429 whichever limit it hit, so the answer does not tell whether an email has an account.
 */
public final class AuthenticationFailureResponses {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationFailureResponses.class);

    private AuthenticationFailureResponses() {
    }

    public static ResponseEntity<ProblemDetail> of(AuthenticationFailure failure) {
        if (failure instanceof AuthenticationFailure.EmailAlreadyRegistered) {
            return problem(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "An account with this email already exists");
        }
        if (failure instanceof AuthenticationFailure.WeakPassword weak) {
            return problem(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", weak.reason());
        }
        if (failure instanceof AuthenticationFailure.InvalidCredentials) {
            return problem(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect");
        }
        if (failure instanceof AuthenticationFailure.AccountLocked) {
            return problem(HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "This account is locked");
        }
        if (failure instanceof AuthenticationFailure.InvalidOrExpiredRefreshToken) {
            return invalidRefreshToken();
        }
        if (failure instanceof AuthenticationFailure.RefreshTokenReuseDetected reuse) {
            log.warn("Refresh token reuse detected for account {}; its session was ended", reuse.accountId().value());
            return invalidRefreshToken();
        }
        if (failure instanceof AuthenticationFailure.InvalidOrExpiredRegistrationLink) {
            return problem(HttpStatus.BAD_REQUEST, "INVALID_REGISTRATION_LINK",
                    "This registration link is invalid, used, replaced or expired. Register again to get a new one");
        }
        if (failure instanceof AuthenticationFailure.InvalidOrExpiredPasswordResetLink) {
            return problem(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD_RESET_LINK",
                    "This password reset link is invalid, used, replaced or expired. Ask for a new one");
        }
        if (failure instanceof AuthenticationFailure.InvalidOrExpiredCode) {
            return problem(HttpStatus.BAD_REQUEST, "INVALID_CODE",
                    "This code is wrong, used, replaced or expired. Check it, or ask for a new one");
        }
        if (failure instanceof AuthenticationFailure.DisplayNameRequired) {
            return problem(HttpStatus.BAD_REQUEST, "DISPLAY_NAME_REQUIRED",
                    "No account has this number yet. Send the same code again with a displayName to sign up");
        }
        if (failure instanceof AuthenticationFailure.CountryNotSupported notSupported) {
            return problem(HttpStatus.BAD_REQUEST, "COUNTRY_NOT_SUPPORTED", "Codes can only be sent to numbers "
                    + "starting with " + String.join(" or ", notSupported.countryCodes()));
        }
        if (failure instanceof AuthenticationFailure.MobileNumberNeededToLogIn) {
            return problem(HttpStatus.CONFLICT, "MOBILE_NUMBER_NEEDED_TO_LOG_IN",
                    "This account has no email and password, so its mobile number is its only way to log in. Add "
                            + "a different number instead");
        }
        if (failure instanceof AuthenticationFailure.MobileNumberHasOwnAccount) {
            return problem(HttpStatus.CONFLICT, "MOBILE_NUMBER_HAS_ITS_OWN_ACCOUNT",
                    "This number was used to sign up its own account, so it cannot be added here. Log in with the "
                            + "number to use that account");
        }
        throw new IllegalStateException("No HTTP response defined for " + failure.getClass().getName());
    }

    /** Retry-After is in whole seconds, rounded up, so a client that waits that long fits the limit again. */
    public static ResponseEntity<ProblemDetail> tooManyAttempts(Duration retryAfter) {
        long seconds = Math.max(1, (retryAfter.toMillis() + 999) / 1000);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "Too many attempts, try again later");
        problem.setProperty("code", "TOO_MANY_ATTEMPTS");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(problem);
    }

    private static ResponseEntity<ProblemDetail> invalidRefreshToken() {
        return problem(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh token is invalid or expired");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }
}