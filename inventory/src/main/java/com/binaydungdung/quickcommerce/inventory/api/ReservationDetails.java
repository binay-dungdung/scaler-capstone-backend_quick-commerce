package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.List;

/** endedAt is null while the reservation is active. expiresAt is null once it is held until picked. */
public record ReservationDetails(
        ReservationId id,
        StoreId storeId,
        List<ReservationItem> items,
        ReservationStatus status,
        Instant createdAt,
        Instant expiresAt,
        Instant endedAt
) {
}