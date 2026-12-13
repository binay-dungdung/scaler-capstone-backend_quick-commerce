package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Razorpay's error body: {"error": {"code": "BAD_REQUEST_ERROR", "description": "..."}}. */
@JsonIgnoreProperties(ignoreUnknown = true)
record RazorpayError(Detail error) {

    String description() {
        return error == null || error.description() == null || error.description().isBlank()
                ? "Razorpay gave no reason" : error.description();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Detail(String code, String description) {
    }
}
