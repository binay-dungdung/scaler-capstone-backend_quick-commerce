package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.util.Objects;

/**
 * What the gateway tells us about a payment or a refund through its webhook, after the signature was checked. eventId
 * is the gateway's own id for the event; the gateway sends an event again until we answer, so the same id can arrive
 * more than once.
 */
public sealed interface GatewayEvent {

    String eventId();

    /** The customer paid and the gateway captured the money. */
    record PaymentCaptured(String eventId, String gatewayOrderId, String gatewayPaymentId, Money amount)
            implements GatewayEvent {

        public PaymentCaptured {
            requireText(eventId, "eventId");
            requireText(gatewayOrderId, "gatewayOrderId");
            requireText(gatewayPaymentId, "gatewayPaymentId");
            Objects.requireNonNull(amount, "amount must not be null");
        }
    }

    /** One attempt failed, such as a declined card. The customer can still try again. */
    record PaymentAttemptFailed(String eventId, String gatewayOrderId, String gatewayPaymentId, String reason)
            implements GatewayEvent {

        public PaymentAttemptFailed {
            requireText(eventId, "eventId");
            requireText(gatewayOrderId, "gatewayOrderId");
            requireText(gatewayPaymentId, "gatewayPaymentId");
            reason = reason == null || reason.isBlank() ? "unknown" : reason.strip();
        }
    }

    /**
     * The money of a refund went back to the customer. refundId and round are ours: we send them with the refund, and
     * the gateway sends them back, so the event finds its refund even before the refund job saved the gateway's id.
     */
    record RefundSucceeded(String eventId, RefundId refundId, int round, String gatewayRefundId)
            implements GatewayEvent {

        public RefundSucceeded {
            requireText(eventId, "eventId");
            Objects.requireNonNull(refundId, "refundId must not be null");
            requireRound(round);
            requireText(gatewayRefundId, "gatewayRefundId");
        }
    }

    /** The gateway could not pay a refund out, or the customer's bank sent the money back. */
    record RefundFailed(String eventId, RefundId refundId, int round, String gatewayRefundId, String reason)
            implements GatewayEvent {

        public RefundFailed {
            requireText(eventId, "eventId");
            Objects.requireNonNull(refundId, "refundId must not be null");
            requireRound(round);
            requireText(gatewayRefundId, "gatewayRefundId");
            reason = reason == null || reason.isBlank() ? "unknown" : reason.strip();
        }
    }

    private static void requireRound(int round) {
        if (round < 1) {
            throw new IllegalArgumentException("round must be at least 1, was " + round);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
