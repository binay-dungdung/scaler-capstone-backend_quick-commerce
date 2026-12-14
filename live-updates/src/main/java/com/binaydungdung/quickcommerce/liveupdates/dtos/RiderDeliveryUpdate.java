package com.binaydungdung.quickcommerce.liveupdates.dtos;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;

import java.time.Instant;
import java.util.UUID;

/**
 * The current-delivery event on a rider's stream: the order the rider has now, or null in delivery when they have
 * none. The app reads the order's address and items from the rider delivery endpoint when the order changes.
 */
public record RiderDeliveryUpdate(Delivery delivery) {

    public record Delivery(UUID orderId, UUID storeId, DeliveryStatus status, Instant packedAt, Instant assignedAt,
                           Instant pickedUpAt) {
    }

    public static RiderDeliveryUpdate none() {
        return new RiderDeliveryUpdate(null);
    }

    public static RiderDeliveryUpdate of(DeliveryDetails delivery) {
        return new RiderDeliveryUpdate(new Delivery(delivery.orderId().value(), delivery.storeId().value(),
                delivery.status(), delivery.packedAt(), delivery.assignedAt(), delivery.pickedUpAt()));
    }

    public static RiderDeliveryUpdate of(DeliveryStatusChanged event) {
        return new RiderDeliveryUpdate(new Delivery(event.orderId(), event.storeId(), event.status(),
                event.packedAt(), event.assignedAt(), event.pickedUpAt()));
    }
}
