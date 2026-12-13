package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A product was added or changed. Published in the transaction that saves the change, and carries the whole product
 * as it is after it, with the names of its category and of the category's parent (null for a top-level category), so
 * a read copy such as the search index never has to read the catalog back. version goes up by one with every change
 * of the product: a consumer keeps the version it holds and skips an event that is not newer, because retries can
 * deliver an older event after a newer one. Keyed by product, so one product's events are read in order.
 */
public record ProductChanged(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID productId,
        long version,
        String name,
        String brand,
        String description,
        String packSize,
        UUID categoryId,
        String categoryName,
        UUID parentCategoryId,
        String parentCategoryName,
        BigDecimal mrp,
        BigDecimal price,
        String currency,
        int maxPerOrder,
        boolean active,
        Instant createdAt
) implements DomainEvent {

    public static final String TOPIC = "catalog.product-events";

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return productId.toString();
    }
}
