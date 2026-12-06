package com.binaydungdung.quickcommerce.payment.web;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.gateway.MinorUnits;
import com.binaydungdung.quickcommerce.payment.gateway.razorpay.RazorpayPayment;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Optional;

/**
 * A webhook event as Razorpay sends it: the event name, and the payment it is about under payload.payment.entity.
 * Razorpay adds many fields we do not read. Its event id comes in a header, not in the body.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RazorpayWebhookRequest(String event, Payload payload) {

    static final String PAYMENT_CAPTURED = "payment.captured";
    static final String PAYMENT_FAILED = "payment.failed";

    /**
     * Empty for an event we do not act on, such as order.paid, which repeats payment.captured, or a payment that
     * belongs to no order, such as one made through a payment link. Throws IllegalArgumentException when a field the
     * event needs is missing or invalid.
     */
    Optional<GatewayEvent> toEvent(String eventId) {
        if (event == null || event.isBlank()) {
            throw new IllegalArgumentException("event must be set");
        }
        if (!PAYMENT_CAPTURED.equals(event) && !PAYMENT_FAILED.equals(event)) {
            return Optional.empty();
        }
        RazorpayPayment payment = payload == null || payload.payment() == null ? null : payload.payment().entity();
        if (payment == null) {
            throw new IllegalArgumentException("payload.payment.entity must be set");
        }
        if (payment.orderId() == null) {
            return Optional.empty();
        }
        if (PAYMENT_FAILED.equals(event)) {
            return Optional.of(new GatewayEvent.PaymentAttemptFailed(eventId, payment.orderId(), payment.id(),
                    payment.failureReason()));
        }
        if (payment.currency() == null) {
            throw new IllegalArgumentException("payload.payment.entity.currency must be set");
        }
        return Optional.of(new GatewayEvent.PaymentCaptured(eventId, payment.orderId(), payment.id(),
                MinorUnits.toMoney(payment.amount(), payment.currency())));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(PaymentEntity payment) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentEntity(RazorpayPayment entity) {
    }
}