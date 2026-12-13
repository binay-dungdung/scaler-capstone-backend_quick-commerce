package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * An order was placed or moved to a new status. Published in the transaction that places or moves it, so it exists
 * if and only if that change is saved. It carries the whole order as it is after the change, so a consumer never has
 * to read the order back, and would not see a later status if it did. previousStatus is null when the order was just
 * placed. source and changedBy are those of the last history entry. Keyed by order, so one order's events are read in
 * the order they happened, and correlated by order, so every event about one order can be found together.
 */
public record OrderStatusChanged(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID orderId,
        UUID accountId,
        UUID storeId,
        OrderStatus status,
        OrderStatus previousStatus,
        StatusChangeSource source,
        UUID changedBy,
        PaymentMethod paymentMethod,
        BigDecimal total,
        String currency,
        List<Item> items,
        String deliveryAddress,
        double deliveryLatitude,
        double deliveryLongitude,
        Instant placedAt,
        Instant promisedBy,
        List<Change> history
) implements DomainEvent {

    public static final String TOPIC = "ordering.order-events";

    public OrderStatusChanged {
        items = List.copyOf(items);
        history = List.copyOf(history);
    }

    /** order is as it is after the change; its last history entry is the change. */
    public static OrderStatusChanged of(OrderDetails order, UUID accountId) {
        List<OrderStatusChange> changes = order.history();
        OrderStatusChange last = changes.get(changes.size() - 1);
        OrderStatus previous = changes.size() < 2 ? null : changes.get(changes.size() - 2).status();
        return new OrderStatusChanged(UUID.randomUUID(), last.changedAt(), order.id().value(), Optional.empty(),
                order.id().value(), accountId, order.storeId().value(), order.status(), previous, last.source(),
                last.changedBy() == null ? null : last.changedBy().value(), order.paymentMethod(),
                order.total().amount(), order.total().currency().getCurrencyCode(),
                order.items().stream().map(Item::of).toList(), order.deliveryAddress().text(),
                order.deliveryAddress().location().latitude(), order.deliveryAddress().location().longitude(),
                order.placedAt(), order.promisedBy(), changes.stream().map(Change::of).toList());
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return orderId.toString();
    }

    /** Prices are in the order's currency. */
    public record Item(UUID productId, String name, String packSize, int quantity, BigDecimal price,
                       BigDecimal lineTotal) {

        static Item of(OrderItemDetails item) {
            return new Item(item.productId().value(), item.name(), item.packSize(), item.quantity(),
                    item.price().amount(), item.lineTotal().amount());
        }
    }

    public record Change(OrderStatus status, Instant changedAt, StatusChangeSource source, UUID changedBy) {

        static Change of(OrderStatusChange change) {
            return new Change(change.status(), change.changedAt(), change.source(),
                    change.changedBy() == null ? null : change.changedBy().value());
        }
    }
}
