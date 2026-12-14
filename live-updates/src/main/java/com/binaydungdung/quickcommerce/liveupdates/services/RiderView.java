package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.liveupdates.dtos.RiderDeliveryUpdate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A rider's stream: a current-delivery event whenever the order they have changes, so the app no longer asks every
 * few seconds whether it has been given one. It shows the order while it is ASSIGNED or PICKED_UP to them, and none
 * once it is delivered or given back. The versions of the last deliveries seen are kept, to drop an event that is
 * not newer.
 */
public class RiderView implements StreamView {

    private static final int REMEMBERED_DELIVERIES = 100;

    private final UUID riderId;
    private final Map<UUID, Long> versions = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Long> eldest) {
            return size() > REMEMBERED_DELIVERIES;
        }
    };
    private UUID currentOrderId;

    public RiderView(UUID riderId) {
        this.riderId = riderId;
    }

    @Override
    public List<LiveEvent> render(Object update) {
        if (update instanceof RiderSnapshot snapshot) {
            if (snapshot.delivery() == null) {
                currentOrderId = null;
                return List.of(new LiveEvent("current-delivery", null, RiderDeliveryUpdate.none()));
            }
            versions.put(snapshot.delivery().orderId().value(), snapshot.delivery().version());
            currentOrderId = snapshot.delivery().orderId().value();
            return List.of(new LiveEvent("current-delivery", null, RiderDeliveryUpdate.of(snapshot.delivery())));
        }
        if (update instanceof DeliveryStatusChanged event) {
            return deliveryChanged(event);
        }
        return List.of();
    }

    private List<LiveEvent> deliveryChanged(DeliveryStatusChanged event) {
        Long seen = versions.get(event.orderId());
        if (seen != null && event.version() <= seen) {
            return List.of();
        }
        versions.put(event.orderId(), event.version());
        boolean theirs = riderId.equals(event.riderId())
                && (event.status() == DeliveryStatus.ASSIGNED || event.status() == DeliveryStatus.PICKED_UP);
        if (theirs) {
            currentOrderId = event.orderId();
            return List.of(new LiveEvent("current-delivery", null, RiderDeliveryUpdate.of(event)));
        }
        if (event.orderId().equals(currentOrderId)) {
            currentOrderId = null;
            return List.of(new LiveEvent("current-delivery", null, RiderDeliveryUpdate.none()));
        }
        return List.of();
    }
}
