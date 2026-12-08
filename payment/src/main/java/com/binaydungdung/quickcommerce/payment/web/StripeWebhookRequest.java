package com.binaydungdung.quickcommerce.payment.web;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.gateway.stripe.StripePaymentIntent;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Optional;

/**
 * A webhook event as Stripe sends it: the event's id and type, and the PaymentIntent it is about under data.object.
 * Stripe adds many fields we do not read.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StripeWebhookRequest(String id, String type, Data data) {

    static final String PAYMENT_SUCCEEDED = "payment_intent.succeeded";
    static final String PAYMENT_FAILED = "payment_intent.payment_failed";

    /**
     * Empty for an event we do not act on, or a PaymentIntent we did not create, such as one made by a payment link.
     * Throws IllegalArgumentException when a field the event needs is missing or invalid.
     */
    Optional<GatewayEvent> toEvent() {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must be set");
        }
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("type must be set");
        }
        if (!PAYMENT_SUCCEEDED.equals(type) && !PAYMENT_FAILED.equals(type)) {
            return Optional.empty();
        }
        StripePaymentIntent intent = data == null ? null : data.object();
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Data(StripePaymentIntent object) {
    }
}
