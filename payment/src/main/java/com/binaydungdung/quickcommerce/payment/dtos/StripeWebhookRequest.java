package com.binaydungdung.quickcommerce.payment.dtos;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import com.binaydungdung.quickcommerce.payment.gateways.stripe.StripePaymentIntent;
import com.binaydungdung.quickcommerce.payment.gateways.stripe.StripeRefund;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * A webhook event as Stripe sends it: the event's id and type, and the object it is about under data.object, which is
 * a PaymentIntent for payment_intent events and a Refund for refund events. data.object is kept as JSON until the
 * type says which one it is. Stripe adds many fields we do not read.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StripeWebhookRequest(String id, String type, Data data) {

    static final String PAYMENT_SUCCEEDED = "payment_intent.succeeded";
    static final String PAYMENT_FAILED = "payment_intent.payment_failed";
    static final String REFUND_UPDATED = "refund.updated";
    static final String REFUND_FAILED = "refund.failed";

    /**
     * Empty for an event we do not act on, a PaymentIntent or refund we did not create, such as one made by a payment
     * link or in the dashboard, or a refund that is still on its way. Throws IllegalArgumentException when a field the
     * event needs is missing or invalid.
     */
    public Optional<GatewayEvent> toEvent(ObjectMapper objectMapper) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must be set");
        }
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("type must be set");
        }
        if (REFUND_UPDATED.equals(type) || REFUND_FAILED.equals(type)) {
            return refundEvent(object(objectMapper, StripeRefund.class));
        }
        if (!PAYMENT_SUCCEEDED.equals(type) && !PAYMENT_FAILED.equals(type)) {
            return Optional.empty();
        }
        StripePaymentIntent intent = object(objectMapper, StripePaymentIntent.class);
        if (intent == null || intent.id() == null || intent.id().isBlank()) {
            throw new IllegalArgumentException("data.object.id must be set");
        }
        if (!intent.isOurs()) {
            return Optional.empty();
        }
        if (PAYMENT_FAILED.equals(type)) {
            return Optional.of(new GatewayEvent.PaymentAttemptFailed(id, intent.id(), intent.failedAttemptId(),
                    intent.failureReason()));
        }
        if (intent.latestCharge() == null || intent.latestCharge().isBlank()) {
            throw new IllegalArgumentException("data.object.latest_charge must be set");
        }
        if (intent.currency() == null || intent.currency().isBlank()) {
            throw new IllegalArgumentException("data.object.currency must be set");
        }
        return Optional.of(new GatewayEvent.PaymentCaptured(id, intent.id(), intent.latestCharge(),
                intent.received()));
    }

    /**
     * refund.updated comes for every change, such as a reference number added while the money is on its way, so only
     * a refund that succeeded or failed becomes an event. refund.failed says the same as refund.updated to failed, and
     * whichever comes second changes nothing.
     */
    private Optional<GatewayEvent> refundEvent(StripeRefund refund) {
        if (refund == null || refund.id() == null || refund.id().isBlank()) {
            throw new IllegalArgumentException("data.object.id must be set");
        }
        Optional<RefundReference> reference = RefundReference.read(refund.metadata());
        if (reference.isEmpty()) {
            return Optional.empty();
        }
        GatewayRefund answer = refund.toGatewayRefund();
        return switch (answer.status()) {
            case REFUNDED -> Optional.of(new GatewayEvent.RefundSucceeded(id, reference.get().refundId(),
                    reference.get().round(), refund.id()));
            case FAILED -> Optional.of(new GatewayEvent.RefundFailed(id, reference.get().refundId(),
                    reference.get().round(), refund.id(), answer.failureReason()));
            case PROCESSING -> Optional.empty();
        };
    }

    private <T> T object(ObjectMapper objectMapper, Class<T> type) {
        if (data == null || data.object() == null || data.object().isNull()) {
            return null;
        }
        try {
            return objectMapper.treeToValue(data.object(), type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("data.object is not a valid " + type.getSimpleName());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Data(JsonNode object) {
    }
}
