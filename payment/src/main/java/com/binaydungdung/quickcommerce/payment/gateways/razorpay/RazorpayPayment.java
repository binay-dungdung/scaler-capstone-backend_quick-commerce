package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The fields we read of a Razorpay payment, which is one attempt to pay an order: an order can have failed payments
 * and at most one captured one. captured stays true after the payment is refunded, while status moves to refunded.
 * amount is in the currency's smallest unit, such as paise.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RazorpayPayment(
        String id,
        long amount,
        String currency,
        String status,
        boolean captured,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("error_description") String errorDescription,
        @JsonProperty("error_reason") String errorReason
) {

    /** Razorpay's description of why the attempt failed, or its short reason code when there is no description. */
    public String failureReason() {
        if (errorDescription != null && !errorDescription.isBlank()) {
            return errorDescription;
        }
        return errorReason;
    }
}