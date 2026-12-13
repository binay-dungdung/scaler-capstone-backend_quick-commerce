package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * The fields we read of a Razorpay refund. status is pending while the money is on its way, then processed or failed.
 * Razorpay answers notes with no entries as an empty list instead of an object, so notes is read as any JSON value.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RazorpayRefund(
        String id,
        long amount,
        String currency,
        String status,
        @JsonProperty("payment_id") String paymentId,
        Object notes
) {

    static final String PROCESSED = "processed";
    static final String FAILED = "failed";

    /** The notes as text values, or an empty map when there are none. */
    public Map<String, String> notesAsText() {
        if (!(notes instanceof Map<?, ?> map)) {
            return Map.of();
        }
        return map.entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                .collect(Collectors.toUnmodifiableMap(entry -> entry.getKey().toString(),
                        entry -> entry.getValue().toString()));
    }

    GatewayRefund toGatewayRefund() {
        if (PROCESSED.equals(status)) {
            return new GatewayRefund(id, GatewayRefund.Status.REFUNDED, null);
        }
        if (FAILED.equals(status)) {
            return new GatewayRefund(id, GatewayRefund.Status.FAILED, "Razorpay could not pay the refund out");
        }
        return new GatewayRefund(id, GatewayRefund.Status.PROCESSING, null);
    }
}
