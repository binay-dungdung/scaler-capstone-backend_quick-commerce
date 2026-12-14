package com.binaydungdung.quickcommerce.liveupdates.dtos;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;

import java.time.Instant;
import java.util.UUID;

/** The delivery event on a customer's stream: as on the delivery tracking endpoint, with no rider id. */
public record DeliveryUpdate(UUID orderId, DeliveryStatus status, Instant packedAt, Instant assignedAt,
                             Instant pickedUpAt, Instant deliveredAt) {

    public static DeliveryUpdate of(DeliveryDetails delivery) {
        return new DeliveryUpdate(delivery.orderId().value(), delivery.status(), delivery.packedAt(),
                delivery.assignedAt(), delivery.pickedUpAt(), delivery.deliveredAt());
    }

    public static DeliveryUpdate of(DeliveryStatusChanged event) {
        return new DeliveryUpdate(event.orderId(), event.status(), event.packedAt(), event.assignedAt(),
                event.pickedUpAt(), event.deliveredAt());
    }
}
