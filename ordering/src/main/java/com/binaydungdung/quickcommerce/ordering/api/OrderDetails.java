package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shareddomain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.List;

/** history has every status the order had, oldest first, starting with CONFIRMED when it was placed. */
public record OrderDetails(
        OrderId id,
        StoreId storeId,
        OrderStatus status,
        List<OrderItemDetails> items,
        Money total,
        PaymentMethod paymentMethod,
        DeliveryAddress deliveryAddress,
        Instant placedAt,
        List<OrderStatusChange> history
) {

    public OrderDetails {
        items = List.copyOf(items);
        history = List.copyOf(history);
    }
}