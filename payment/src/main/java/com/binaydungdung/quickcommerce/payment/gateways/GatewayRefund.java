package com.binaydungdung.quickcommerce.payment.gateways;

import java.util.Objects;

/**
 * A refund as the gateway sees it. id is null only when the gateway refused to make the refund at all; then status is
 * FAILED and failureReason says why.
 */
public record GatewayRefund(String id, Status status, String failureReason) {

    public GatewayRefund {
        Objects.requireNonNull(status, "status must not be null");
        if (id == null && status != Status.FAILED) {
            throw new IllegalArgumentException("Only a refused refund has no id");
        }
        if (status == Status.FAILED && (failureReason == null || failureReason.isBlank())) {
            failureReason = "unknown";
        }
    }

    public static GatewayRefund refused(String reason) {
        return new GatewayRefund(null, Status.FAILED, reason);
    }

    public enum Status {
        /** The gateway took the refund; the money is on its way. */
        PROCESSING,
        /** The money went back to the customer. */
        REFUNDED,
        /** The refund was refused, or failed after the gateway took it. */
        FAILED
    }
}
