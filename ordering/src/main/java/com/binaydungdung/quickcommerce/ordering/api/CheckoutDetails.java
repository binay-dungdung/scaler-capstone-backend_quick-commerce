package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The cart's items with today's prices, held in the store until expiresAt. The customer places the order before then,
 * or the units go back to the store. estimatedDeliveryTime is how long the order would take to arrive if placed now,
 * and null when no estimate can be made.
 */
public record CheckoutDetails(
        CheckoutId id,
        StoreId storeId,
        List<CheckoutItemDetails> items,
        Money total,
        boolean pricesChanged,
        DeliveryAddress deliveryAddress,
        Instant expiresAt,
        Duration estimatedDeliveryTime
) {

    public CheckoutDetails {
        items = List.copyOf(items);
    }
}