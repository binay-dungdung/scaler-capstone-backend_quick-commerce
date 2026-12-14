package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.liveupdates.services.LiveStream;
import com.binaydungdung.quickcommerce.liveupdates.services.OpenFailure;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;

/**
 * What the stream endpoints answer. A stream is sent with X-Accel-Buffering: no, so nginx passes each event on as it
 * comes instead of holding it in its buffer, and is never cached. Spring MVC streams a response only from a method
 * declared to return one, so a refusal is thrown, and the API's exception handler turns it into the usual problem
 * JSON, whatever the client said it accepts.
 */
final class StreamResponses {

    static final String LAST_EVENT_ID = "Last-Event-ID";

    private StreamResponses() {
    }

    static ResponseEntity<SseEmitter> stream(LiveStream stream) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Accel-Buffering", "no")
                .body(stream.emitter());
    }

    static ErrorResponseException refused(OpenFailure failure) {
        return switch (failure) {
            case NOT_READY -> problem(HttpStatus.SERVICE_UNAVAILABLE, "LIVE_UPDATES_NOT_READY",
                    "Live updates are starting on this server; try again shortly", true);
            case SERVER_FULL -> problem(HttpStatus.SERVICE_UNAVAILABLE, "LIVE_UPDATES_FULL",
                    "This server has as many live update streams as it can hold; try again shortly", true);
            case TOO_MANY_FOR_ACCOUNT -> problem(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_STREAMS",
                    "You have as many live update streams open as you can; close one first", true);
        };
    }

    static ErrorResponseException problem(HttpStatus status, String code, String detail, boolean retryLater) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        ErrorResponseException exception = new ErrorResponseException(status, problem, null);
        if (retryLater) {
            exception.getHeaders().set(HttpHeaders.RETRY_AFTER, "5");
        }
        return exception;
    }

    /** When the caller's access token expires; null when the caller has none, as in tests. */
    static Instant tokenExpiresAt(Authentication caller) {
        return caller instanceof JwtAuthenticationToken jwt ? jwt.getToken().getExpiresAt() : null;
    }
}
