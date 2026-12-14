package com.binaydungdung.quickcommerce.delivery.models;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * The delivery of one packed order, keyed by the order id. Rows are added by DeliveryRepository's insert, which does
 * nothing for an order that has one; the service changes a delivery only while it holds the row's lock.
 */
@Entity
@Table(schema = "delivery", name = "deliveries")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Delivery {

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeliveryStatus status;

    @Column(name = "rider_id")
    private UUID riderId;

    @Column(name = "packed_at", nullable = false, updatable = false)
    private Instant packedAt;

    @Column(name = "assigned_at")
    private Instant assignedAt;

    @Column(name = "picked_up_at")
    private Instant pickedUpAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    public void assignTo(UUID rider, Instant now) {
        require(DeliveryStatus.WAITING_FOR_RIDER);
        status = DeliveryStatus.ASSIGNED;
        riderId = rider;
        assignedAt = now;
    }

    public void pickUp(Instant now) {
        require(DeliveryStatus.ASSIGNED);
        status = DeliveryStatus.PICKED_UP;
        pickedUpAt = now;
    }

    public void deliver(Instant now) {
        require(DeliveryStatus.PICKED_UP);
        status = DeliveryStatus.DELIVERED;
        deliveredAt = now;
    }

    private void require(DeliveryStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("delivery of order " + orderId + " is " + status + ", not " + expected);
        }
    }
}
