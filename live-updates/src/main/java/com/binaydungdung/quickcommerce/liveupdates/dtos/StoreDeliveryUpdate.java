package com.binaydungdung.quickcommerce.liveupdates.dtos;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;

import java.time.Instant;
import java.util.UUID;

/**
 * The delivery event on a store's stream: a delivery from the store started, was given to a rider or back, was picked
 * up or was delivered. version is the delivery's, as on the store deliveries endpoint.
 */
public record StoreDeliveryUpdate(UUID orderId, DeliveryStatus status, UUID riderId, Instant packedAt,
                                  Instant assignedAt, Instant pickedUpAt, Instant deliveredAt, long version) {

    public static StoreDeliveryUpdate of(DeliveryStatusChanged event) {
        return new StoreDeliveryUpdate(event.orderId(), event.status(), event.riderId(), event.packedAt(),
                event.assignedAt(), event.pickedUpAt(), event.deliveredAt(), event.version());
    }
}
