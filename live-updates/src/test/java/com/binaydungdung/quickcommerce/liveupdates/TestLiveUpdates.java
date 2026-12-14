package com.binaydungdung.quickcommerce.liveupdates;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgress;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Values and events shared by the live update tests: Binay's order 2b9d4c61 from the Koramangala store, carried by one
 * rider. The order's steps are a minute apart from NOW; the delivery's times follow PACKED.
 */
public final class TestLiveUpdates {

    public static final Instant NOW = Instant.parse("2026-12-13T04:30:00Z");
    public static final UUID ORDER = UUID.fromString("2b9d4c61-7e0a-4f3b-9c1d-8e5f6a7b0c12");
    public static final UUID STORE = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    public static final UUID BINAY = UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40");
    public static final UUID RIDER = UUID.fromString("5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d01");
    public static final UUID OTHER_RIDER = UUID.fromString("6e7f8091-a2b3-4c4d-9e5f-6a7b8c9d0e12");

    private TestLiveUpdates() {
    }

    /** The order after moving through the statuses, as the ordering module reads it. */
    public static OrderProgress progress(OrderStatus... statuses) {
        return new OrderProgress(new OrderId(ORDER), new AccountId(BINAY), new StoreId(STORE),
                statuses[statuses.length - 1], NOW, NOW.plus(Duration.ofMinutes(15)), history(statuses));
    }

    /** The event published when the order moved to the last of the statuses. */
    public static OrderStatusChanged orderChanged(OrderStatus... statuses) {
        List<OrderStatusChange> history = history(statuses);
        List<OrderStatusChanged.Change> changes = history.stream()
                .map(change -> new OrderStatusChanged.Change(change.status(), change.changedAt(), change.source(),
                        change.changedBy() == null ? null : change.changedBy().value()))
                .toList();
        OrderStatusChange last = history.get(history.size() - 1);
        return new OrderStatusChanged(UUID.randomUUID(), last.changedAt(), ORDER, Optional.empty(), ORDER, BINAY,
                STORE, last.status(), statuses.length < 2 ? null : statuses[statuses.length - 2], last.source(),
                null, PaymentMethod.CASH_ON_DELIVERY, new BigDecimal("54.00"), "INR",
                List.of(new OrderStatusChanged.Item(UUID.randomUUID(), "Toned Milk", "500 ml", 2,
                        new BigDecimal("27.00"), new BigDecimal("54.00"))),
                "Flat 4B, 12th Main, Indiranagar, Bengaluru", 12.9716, 77.6412, NOW,
                NOW.plus(Duration.ofMinutes(15)), changes);
    }

    /** The delivery at the version, with the rider (null while waiting). */
    public static DeliveryDetails delivery(DeliveryStatus status, UUID rider, long version) {
        return new DeliveryDetails(new OrderId(ORDER), new StoreId(STORE), status,
                rider == null ? null : new AccountId(rider), packedAt(), rider == null ? null : assignedAt(),
                status == DeliveryStatus.PICKED_UP || status == DeliveryStatus.DELIVERED ? pickedUpAt() : null,
                status == DeliveryStatus.DELIVERED ? pickedUpAt().plus(Duration.ofMinutes(10)) : null, version);
    }

    public static DeliveryStatusChanged deliveryChanged(DeliveryStatus status, UUID rider, UUID previousRider,
                                                        long version) {
        DeliveryDetails delivery = delivery(status, rider, version);
        return new DeliveryStatusChanged(UUID.randomUUID(), NOW.plus(Duration.ofMinutes(version + 3)), ORDER,
                Optional.empty(), ORDER, STORE, BINAY, status, rider, previousRider, delivery.packedAt(),
                delivery.assignedAt(), delivery.pickedUpAt(), delivery.deliveredAt(), version);
    }

    public static RiderLocationRecorded location(UUID rider, double latitude, double longitude, Instant at) {
        return RiderLocationRecorded.of(rider, STORE, ORDER, latitude, longitude, at);
    }

    public static Instant packedAt() {
        return NOW.plus(Duration.ofMinutes(3));
    }

    public static Instant assignedAt() {
        return NOW.plus(Duration.ofMinutes(4));
    }

    public static Instant pickedUpAt() {
        return NOW.plus(Duration.ofMinutes(5));
    }

    private static List<OrderStatusChange> history(OrderStatus... statuses) {
        List<OrderStatusChange> history = new ArrayList<>();
        for (int i = 0; i < statuses.length; i++) {
            history.add(new OrderStatusChange(statuses[i], NOW.plus(Duration.ofMinutes(i)),
                    i == 0 ? StatusChangeSource.CUSTOMER : StatusChangeSource.STORE, new AccountId(BINAY)));
        }
        return history;
    }
}
