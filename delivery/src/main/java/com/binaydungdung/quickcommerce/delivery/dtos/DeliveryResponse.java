package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;

import java.time.Instant;
import java.util.UUID;

/** riderId and assignedAt are null while the delivery waits for a rider. */
public record DeliveryResponse(UUID orderId, UUID storeId, DeliveryStatus status, UUID riderId, Instant packedAt,
                               Instant assignedAt, Instant pickedUpAt, Instant deliveredAt) {

    public static DeliveryResponse of(DeliveryDetails delivery) {
        return new DeliveryResponse(delivery.orderId().value(), delivery.storeId().value(), delivery.status(),
                delivery.riderId() == null ? null : delivery.riderId().value(), delivery.packedAt(),
                delivery.assignedAt(), delivery.pickedUpAt(), delivery.deliveredAt());
    }
}
