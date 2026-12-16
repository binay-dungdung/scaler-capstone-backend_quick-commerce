package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.delivery.api.RiderDelivery;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the rider needs to carry the order: the store to pick it up from, where it goes, what to hand over, and for
 * cash on delivery the amount to collect. cashToCollect is null for an order paid online.
 */
public record RiderDeliveryResponse(DeliveryResponse delivery, Store store, Address deliveryAddress, List<Item> items,
                                    PaymentMethod paymentMethod, Amount cashToCollect) {

    public record Store(String name, String address, double latitude, double longitude) {
    }

    public record Address(String address, double latitude, double longitude) {
    }

    public record Item(String name, String packSize, int quantity) {
    }

    public record Amount(BigDecimal amount, String currency) {
    }

    public static RiderDeliveryResponse of(RiderDelivery current) {
        OrderDetails order = current.order();
        return new RiderDeliveryResponse(DeliveryResponse.of(current.delivery()),
                new Store(current.store().name(), current.store().address(), current.store().location().latitude(),
                        current.store().location().longitude()),
                new Address(order.deliveryAddress().text(), order.deliveryAddress().location().latitude(),
                        order.deliveryAddress().location().longitude()),
                order.items().stream().map(RiderDeliveryResponse::item).toList(),
                order.paymentMethod(),
                order.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY ? amount(order.total()) : null);
    }

    private static Item item(OrderItemDetails item) {
        return new Item(item.name(), item.packSize(), item.quantity());
    }

    private static Amount amount(Money money) {
        return new Amount(money.amount(), money.currency().getCurrencyCode());
    }
}
