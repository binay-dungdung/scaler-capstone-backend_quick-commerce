package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.util.Objects;

/**
 * What the gateway tells us about a payment through its webhook, after the signature was checked. eventId is the
 * gateway's own id for the event; the gateway sends an event again until we answer, so the same id can arrive more
 * than once.
 */
public sealed interface GatewayEvent {

    String eventId();

    String gatewayOrderId();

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

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}