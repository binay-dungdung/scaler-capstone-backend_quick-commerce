package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A store's stock of a product went from none available to some, or from some to none. Published in the transaction
 * that changes the stock, and only when inStock flips, so a checkout that leaves units on the shelf publishes
 * nothing. version is the stock row's version after the change: it goes up with every change of that store's stock
 * of that product, so a consumer keeps the version it holds for each store and skips an event that is not newer.
 * Keyed by product, so the events of every store for one product are read in order.
 */
public record InStockChanged(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID storeId,
        UUID productId,
        boolean inStock,
        long version
) implements DomainEvent {

    public static final String TOPIC = "inventory.stock-events";

    public static InStockChanged of(UUID storeId, UUID productId, boolean inStock, long version, Instant now) {
        UUID eventId = UUID.randomUUID();
        return new InStockChanged(eventId, now, eventId, Optional.empty(), storeId, productId, inStock, version);
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return productId.toString();
    }
}
