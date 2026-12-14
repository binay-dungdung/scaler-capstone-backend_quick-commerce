package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A delivery started, was given to a rider, was given back, was picked up or was delivered. Published in the
 * transaction of the change, so it exists if and only if the change is saved, and it carries the whole delivery as it
 * is after the change. previousRiderId is the rider who had the order before a change that took it from them (given
 * back), else null. version goes up by one with every change, so a reader that gets an event twice or late drops the
 * one older than what it has. Keyed and correlated by order, like the order's own events.
 */
public record DeliveryStatusChanged(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID orderId,
        UUID storeId,
        UUID customerId,
        DeliveryStatus status,
        UUID riderId,
        UUID previousRiderId,
        Instant packedAt,
        Instant assignedAt,
        Instant pickedUpAt,
        Instant deliveredAt,
        long version
) implements DomainEvent {

    public static final String TOPIC = "delivery.delivery-events";

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return orderId.toString();
    }
}
