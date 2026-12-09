package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.List;

/**
 * history has every status the order had, oldest first, starting with the one it was placed in: CONFIRMED, or
 * PAYMENT_PENDING when it is paid online. payment is the online payment, with the gateway and the gateway order the
 * app opens the gateway's checkout screen with; it is null for cash on delivery.
 */
public record OrderDetails(
        OrderId id,
        StoreId storeId,
        OrderStatus status,
        List<OrderItemDetails> items,
        Money total,
        PaymentMethod paymentMethod,
        DeliveryAddress deliveryAddress,
        Instant placedAt,
        List<OrderStatusChange> history,
        PaymentDetails payment
) {

    public OrderDetails {
        items = List.copyOf(items);
        history = List.copyOf(history);
    }
}
