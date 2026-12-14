package com.binaydungdung.quickcommerce.liveupdates.dtos;

import com.binaydungdung.quickcommerce.ordering.api.OrderProgress;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The order event on a customer's stream: where the order is, with every step so far and when it happened. */
public record OrderUpdate(UUID orderId, OrderStatus status, Instant placedAt, Instant promisedBy, List<Step> history) {

    public record Step(OrderStatus status, Instant changedAt) {
    }

    public static OrderUpdate of(OrderProgress progress) {
        return new OrderUpdate(progress.orderId().value(), progress.status(), progress.placedAt(),
                progress.promisedBy(), progress.history().stream()
                        .map(change -> new Step(change.status(), change.changedAt()))
                        .toList());
    }

    public static OrderUpdate of(OrderStatusChanged event) {
        return new OrderUpdate(event.orderId(), event.status(), event.placedAt(), event.promisedBy(),
                event.history().stream()
                        .map(change -> new Step(change.status(), change.changedAt()))
                        .toList());
    }
}
