package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;

import java.time.Instant;
import java.util.UUID;

/** For the customer: no rider id. riderLocation is null unless the rider has the order and has said where they are. */
public record DeliveryTrackingResponse(UUID orderId, DeliveryStatus status, Instant packedAt, Instant assignedAt,
                                       Instant pickedUpAt, Instant deliveredAt, RiderLocation riderLocation) {

    public record RiderLocation(double latitude, double longitude, Instant recordedAt) {
    }

    public static DeliveryTrackingResponse of(DeliveryTracking tracking) {
        RiderLocation location = tracking.riderLocation() == null ? null
                : new RiderLocation(tracking.riderLocation().latitude(), tracking.riderLocation().longitude(),
                        tracking.riderLocatedAt());
        return new DeliveryTrackingResponse(tracking.delivery().orderId().value(), tracking.delivery().status(),
                tracking.delivery().packedAt(), tracking.delivery().assignedAt(), tracking.delivery().pickedUpAt(),
                tracking.delivery().deliveredAt(), location);
    }
}
