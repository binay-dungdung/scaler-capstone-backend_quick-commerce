package com.binaydungdung.quickcommerce.delivery;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryAddress;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Values shared by the delivery tests. */
public final class TestDelivery {

    public static final Instant NOW = Instant.parse("2026-12-09T04:30:00Z");
    public static final DeliveryAddress HOME =
            new DeliveryAddress("Flat 4B, 12th Main, Indiranagar, Bengaluru", new GeoPoint(12.9716, 77.6412));

    private TestDelivery() {
    }

    /** A cash on delivery order of the customer from the store, with the status, as the ordering module gives it. */
    public static OrderDetails order(OrderId id, StoreId store, AccountId customer, OrderStatus status) {
        Money price = Money.inr(new BigDecimal("27.00"));
        Money total = Money.inr(new BigDecimal("54.00"));
        return new OrderDetails(id, store, status,
                List.of(new OrderItemDetails(new ProductId(UUID.randomUUID()), "Toned Milk", "500 ml", 2, price,
                        total)),
                total, PaymentMethod.CASH_ON_DELIVERY, HOME, NOW, NOW.plus(Duration.ofMinutes(15)),
                List.of(new OrderStatusChange(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, customer)),
                null);
    }
}
