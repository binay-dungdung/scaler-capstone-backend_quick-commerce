package com.binaydungdung.quickcommerce.payment.dtos;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.gateways.MinorUnits;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import com.binaydungdung.quickcommerce.payment.gateways.razorpay.RazorpayPayment;
import com.binaydungdung.quickcommerce.payment.gateways.razorpay.RazorpayRefund;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Optional;

/**
 * A webhook event as Razorpay sends it: the event name, and the payment it is about under payload.payment.entity, or
 * the refund under payload.refund.entity. Razorpay adds many fields we do not read. Its event id comes in a header, not
 * in the body.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RazorpayWebhookRequest(String event, Payload payload) {

    static final String PAYMENT_CAPTURED = "payment.captured";
    static final String PAYMENT_FAILED = "payment.failed";
    static final String REFUND_PROCESSED = "refund.processed";
    static final String REFUND_FAILED = "refund.failed";

    /**
     * Empty for an event we do not act on, such as order.paid, which repeats payment.captured, a payment that belongs
     * to no order, such as one made through a payment link, or a refund made in Razorpay's dashboard. Throws
     * IllegalArgumentException when a field the event needs is missing or invalid.
     */
    public Optional<GatewayEvent> toEvent(String eventId) {
        if (event == null || event.isBlank()) {
            throw new IllegalArgumentException("event must be set");
        }
        if (REFUND_PROCESSED.equals(event) || REFUND_FAILED.equals(event)) {
            return refundEvent(eventId);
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

    private Optional<GatewayEvent> refundEvent(String eventId) {
        RazorpayRefund refund = payload == null || payload.refund() == null ? null : payload.refund().entity();
        if (refund == null || refund.id() == null || refund.id().isBlank()) {
            throw new IllegalArgumentException("payload.refund.entity.id must be set");
        }
        Optional<RefundReference> reference = RefundReference.read(refund.notesAsText());
        if (reference.isEmpty()) {
            return Optional.empty();
        }
        if (REFUND_FAILED.equals(event)) {
            return Optional.of(new GatewayEvent.RefundFailed(eventId, reference.get().refundId(),
                    reference.get().round(), refund.id(), "Razorpay could not pay the refund out"));
        }
        return Optional.of(new GatewayEvent.RefundSucceeded(eventId, reference.get().refundId(),
                reference.get().round(), refund.id()));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(PaymentEntity payment, RefundEntity refund) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RefundEntity(RazorpayRefund entity) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentEntity(RazorpayPayment entity) {
    }
}