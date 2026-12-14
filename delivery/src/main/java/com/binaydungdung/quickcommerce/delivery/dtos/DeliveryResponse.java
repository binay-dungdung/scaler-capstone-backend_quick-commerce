package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * riderId and assignedAt are null while the delivery waits for a rider. version goes up by one with every change, so
 * a client that also follows the store's live updates keeps whichever is newer.
 */
public record DeliveryResponse(UUID orderId, UUID storeId, DeliveryStatus status, UUID riderId, Instant packedAt,
                               Instant assignedAt, Instant pickedUpAt, Instant deliveredAt, long version) {

    public static DeliveryResponse of(DeliveryDetails delivery) {
        return new DeliveryResponse(delivery.orderId().value(), delivery.storeId().value(), delivery.status(),
                delivery.riderId() == null ? null : delivery.riderId().value(), delivery.packedAt(),
                delivery.assignedAt(), delivery.pickedUpAt(), delivery.deliveredAt(), delivery.version());
    }
}
