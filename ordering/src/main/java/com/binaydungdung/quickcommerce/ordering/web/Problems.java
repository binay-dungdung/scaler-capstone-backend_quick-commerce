package com.binaydungdung.quickcommerce.ordering.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.util.Map;

/** Error bodies with a "code" that clients can match on, like every other error the API returns. */
final class Problems {

    private Problems() {
    }

    static ResponseEntity<ProblemDetail> of(HttpStatus status, String code, String detail) {
        return of(status, code, detail, Map.of());
    }

    /** The properties tell the client what to fix, such as which products the store has too few of. */
    static ResponseEntity<ProblemDetail> of(HttpStatus status, String code, String detail,
                                            Map<String, Object> properties) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        properties.forEach(problem::setProperty);
        return ResponseEntity.status(status).body(problem);
    }
}