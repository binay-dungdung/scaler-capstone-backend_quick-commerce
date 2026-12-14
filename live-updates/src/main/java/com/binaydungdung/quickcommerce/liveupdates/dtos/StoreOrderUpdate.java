package com.binaydungdung.quickcommerce.liveupdates.dtos;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * The order event on a store's stream: an order of the store was placed or moved. units counts every unit of every
 * item. changes is how many status changes the order has had, the length of its history on the order endpoints, so a
 * dashboard that loaded its list after opening the stream keeps whichever of the two is newer.
 */
public record StoreOrderUpdate(UUID orderId, OrderStatus status, OrderStatus previousStatus, Instant changedAt,
                               int changes, PaymentMethod paymentMethod, MoneyResponse total, int units,
                               Instant placedAt, Instant promisedBy) {

    public static StoreOrderUpdate of(OrderStatusChanged event) {
        return new StoreOrderUpdate(event.orderId(), event.status(), event.previousStatus(), event.occurredAt(),
                event.history().size(), event.paymentMethod(), new MoneyResponse(event.total(), event.currency()),
                event.items().stream().mapToInt(OrderStatusChanged.Item::quantity).sum(), event.placedAt(),
                event.promisedBy());
    }
}
