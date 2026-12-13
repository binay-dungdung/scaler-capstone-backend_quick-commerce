package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * The fields we read of a Stripe refund. status is pending or requires_action while the money is on its way, then
 * succeeded, failed or canceled; a succeeded refund can still move to failed when the customer's bank sends the money
 * back. failureReason is Stripe's code, such as insufficient_funds or expired_or_canceled_card.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StripeRefund(
        String id,
        long amount,
        String currency,
        String status,
        String charge,
        @JsonProperty("failure_reason") String failureReason,
        Map<String, String> metadata
) {

    static final String SUCCEEDED = "succeeded";
    static final String FAILED = "failed";
    static final String CANCELED = "canceled";

    public StripeRefund {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public GatewayRefund toGatewayRefund() {
        if (SUCCEEDED.equals(status)) {
            return new GatewayRefund(id, GatewayRefund.Status.REFUNDED, null);
        }
        if (FAILED.equals(status) || CANCELED.equals(status)) {
            return new GatewayRefund(id, GatewayRefund.Status.FAILED,
                    failureReason == null || failureReason.isBlank() ? status : failureReason);
        }
        return new GatewayRefund(id, GatewayRefund.Status.PROCESSING, null);
    }
}
