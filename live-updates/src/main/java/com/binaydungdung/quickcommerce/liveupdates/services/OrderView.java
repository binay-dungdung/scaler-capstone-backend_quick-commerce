package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.liveupdates.dtos.DeliveryUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.OrderEndUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.OrderUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.RiderLocationUpdate;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A customer's stream of one order: order, delivery and rider-location events, then end once the order is
 * CANCELLED, or DELIVERED with its delivery delivered. An order event is newer when its history is longer, and a
 * delivery event when its version is higher. The rider's point is shown with the same rules as the delivery tracking
 * endpoint: only while the order is picked up, only from the rider who has it, and only points sent after they were
 * given it, so the customer never sees where the rider was on an earlier trip.
 *
 * <p>Each event's id is the stream's position, the number of order changes and of delivery changes seen, as
 * "changes.deliveryChanges". A client that reconnects with the position of a finished order gets 204, which tells a
 * browser's EventSource to stop.
 */
public class OrderView implements StreamView {

    private final UUID orderId;
    private int orderChanges;
    private long deliveryVersion = -1;
    private OrderStatus orderStatus;
    private DeliveryStatus deliveryStatus;
    private UUID riderId;
    private Instant assignedAt;
    private Instant lastLocationAt;

    public OrderView(UUID orderId) {
        this.orderId = orderId;
    }

    /** The position a client has after seeing the whole snapshot. */
    public static String positionOf(OrderSnapshot snapshot) {
        long deliveryChanges = snapshot.delivery() == null ? 0 : snapshot.delivery().delivery().version() + 1;
        return snapshot.order().history().size() + "." + deliveryChanges;
    }

    /** True when the snapshot is of an order whose stream would end at once. */
    public static boolean isFinished(OrderSnapshot snapshot) {
        OrderStatus status = snapshot.order().status();
        return status == OrderStatus.CANCELLED || (status == OrderStatus.DELIVERED && snapshot.delivery() != null
                && snapshot.delivery().delivery().status() == DeliveryStatus.DELIVERED);
    }

    @Override
    public List<LiveEvent> render(Object update) {
        if (update instanceof OrderSnapshot snapshot) {
            return snapshot(snapshot);
        }
        if (update instanceof OrderStatusChanged event && event.orderId().equals(orderId)) {
            return orderChanged(event);
        }
        if (update instanceof DeliveryStatusChanged event && event.orderId().equals(orderId)) {
            return deliveryChanged(event);
        }
        if (update instanceof RiderLocationRecorded event && orderId.equals(event.orderId())) {
            return riderMoved(event.riderId(), event.latitude(), event.longitude(), event.occurredAt());
        }
        return List.of();
    }

    @Override
    public boolean finished() {
        return orderStatus == OrderStatus.CANCELLED
                || (orderStatus == OrderStatus.DELIVERED && deliveryStatus == DeliveryStatus.DELIVERED);
    }

    @Override
    public LiveEvent lastEvent() {
        return new LiveEvent("end", position(), new OrderEndUpdate(orderStatus));
    }

    private List<LiveEvent> snapshot(OrderSnapshot snapshot) {
        List<LiveEvent> events = new ArrayList<>();
        if (snapshot.order().history().size() > orderChanges) {
            orderChanges = snapshot.order().history().size();
            orderStatus = snapshot.order().status();
            events.add(new LiveEvent("order", position(), OrderUpdate.of(snapshot.order())));
        }
        if (snapshot.delivery() != null && snapshot.delivery().delivery().version() > deliveryVersion) {
            var delivery = snapshot.delivery().delivery();
            deliveryVersion = delivery.version();
            deliveryStatus = delivery.status();
            riderId = delivery.riderId() == null ? null : delivery.riderId().value();
            assignedAt = delivery.assignedAt();
            events.add(new LiveEvent("delivery", position(), DeliveryUpdate.of(delivery)));
            if (snapshot.delivery().riderLocation() != null) {
                events.addAll(riderMoved(riderId, snapshot.delivery().riderLocation().latitude(),
                        snapshot.delivery().riderLocation().longitude(), snapshot.delivery().riderLocatedAt()));
            }
        }
        return events;
    }

    private List<LiveEvent> orderChanged(OrderStatusChanged event) {
        if (event.history().size() <= orderChanges) {
            return List.of();
        }
        orderChanges = event.history().size();
        orderStatus = event.status();
        return List.of(new LiveEvent("order", position(), OrderUpdate.of(event)));
    }

    private List<LiveEvent> deliveryChanged(DeliveryStatusChanged event) {
        if (event.version() <= deliveryVersion) {
            return List.of();
        }
        deliveryVersion = event.version();
        deliveryStatus = event.status();
        riderId = event.riderId();
        assignedAt = event.assignedAt();
        return List.of(new LiveEvent("delivery", position(), DeliveryUpdate.of(event)));
    }

    private List<LiveEvent> riderMoved(UUID rider, double latitude, double longitude, Instant at) {
        if (deliveryStatus != DeliveryStatus.PICKED_UP || rider == null || !rider.equals(riderId)
                || (assignedAt != null && at.isBefore(assignedAt))
                || (lastLocationAt != null && !at.isAfter(lastLocationAt))) {
            return List.of();
        }
        lastLocationAt = at;
        return List.of(new LiveEvent("rider-location", position(), new RiderLocationUpdate(latitude, longitude, at)));
    }

    private String position() {
        return orderChanges + "." + (deliveryVersion + 1);
    }
}
