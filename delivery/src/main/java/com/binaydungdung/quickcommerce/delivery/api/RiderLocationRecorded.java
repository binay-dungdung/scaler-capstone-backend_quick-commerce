package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Where a rider was at occurredAt, as their app sent it. orderId is the order they carry or are going to pick up, and
 * null between orders, so live tracking can follow one order without asking who carries it. Keyed by rider, so one
 * rider's points are read in the order they were sent; correlated by order while there is one, else by rider.
 * Published straight to Kafka, not through the outbox: a rider sends one every few seconds and a lost one is
 * replaced by the next.
 */
public record RiderLocationRecorded(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID riderId,
        UUID storeId,
        UUID orderId,
        double latitude,
        double longitude
) implements DomainEvent {

    public static final String TOPIC = "delivery.rider-locations";

    public static RiderLocationRecorded of(UUID riderId, UUID storeId, UUID orderId, double latitude,
                                           double longitude, Instant at) {
        return new RiderLocationRecorded(UUID.randomUUID(), at, orderId == null ? riderId : orderId,
                Optional.empty(), riderId, storeId, orderId, latitude, longitude);
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return riderId.toString();
    }
}
