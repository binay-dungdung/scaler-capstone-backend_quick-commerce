package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Stripe's error body: {"error": {"type": "invalid_request_error", "code": "...", "message": "..."}}. */
@JsonIgnoreProperties(ignoreUnknown = true)
record StripeError(Detail error) {

    /** Stripe's error code, such as payment_intent_unexpected_state, or null when it gave none. */
    String code() {
        return error == null ? null : error.code();
    }

    String reason() {
        if (error == null) {
            return "Stripe gave no reason";
        }
        if (error.message() != null && !error.message().isBlank()) {
            return error.message();
        }
        return error.code() == null || error.code().isBlank() ? "Stripe gave no reason" : error.code();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Detail(String type, String code, String message) {
    }
}
