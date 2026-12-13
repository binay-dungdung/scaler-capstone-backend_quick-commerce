package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The gateway says a refund's money reached the customer. Published in the transaction that marks the refund
 * REFUNDED. A refund that failed after it was refunded and is sent again can be published a second time, with a new
 * event id and the next round. Keyed by order, like the order's own events, and correlated by order too.
 */
public record RefundCompleted(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID refundId,
        UUID paymentId,
        UUID orderId,
        BigDecimal amount,
        String currency,
        int round,
        GatewayName gateway
) implements DomainEvent {

    public static final String TOPIC = "payment.refund-events";

    public static RefundCompleted of(RefundDetails refund) {
        return new RefundCompleted(UUID.randomUUID(), refund.refundedAt(), refund.orderId(), Optional.empty(),
                refund.id().value(), refund.paymentId().value(), refund.orderId(), refund.amount().amount(),
                refund.amount().currency().getCurrencyCode(), refund.round(), refund.gateway());
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return orderId.toString();
    }
}
