package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.liveupdates.dtos.StoreDeliveryUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.StoreOrderUpdate;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Store staff's stream of one store: an order event when one of its orders is placed or moves, and a delivery event
 * when one of its deliveries changes. It has no snapshot: the dashboard opens the stream, then loads its lists, and
 * keeps the newer of the two for each order. The last orders and deliveries seen are remembered, to drop an event
 * that is not newer.
 */
public class StoreOrdersView implements StreamView {

    private static final int REMEMBERED = 5000;

    private final UUID storeId;
    private final Map<UUID, Integer> orderChanges = remembered();
    private final Map<UUID, Long> deliveryVersions = remembered();

    public StoreOrdersView(UUID storeId) {
        this.storeId = storeId;
    }

    @Override
    public List<LiveEvent> render(Object update) {
        if (update instanceof OrderStatusChanged event && event.storeId().equals(storeId)) {
            Integer seen = orderChanges.get(event.orderId());
            if (seen != null && event.history().size() <= seen) {
                return List.of();
            }
            orderChanges.put(event.orderId(), event.history().size());
            return List.of(new LiveEvent("order", null, StoreOrderUpdate.of(event)));
        }
        if (update instanceof DeliveryStatusChanged event && event.storeId().equals(storeId)) {
            Long seen = deliveryVersions.get(event.orderId());
            if (seen != null && event.version() <= seen) {
                return List.of();
            }
            deliveryVersions.put(event.orderId(), event.version());
            return List.of(new LiveEvent("delivery", null, StoreDeliveryUpdate.of(event)));
        }
        return List.of();
    }

    private static <V> Map<UUID, V> remembered() {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<UUID, V> eldest) {
                return size() > REMEMBERED;
            }
        };
    }
}
