package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.time.Instant;
import java.util.List;

/**
 * The cart's items with today's prices, held in the store until expiresAt. The customer places the order before then,
 * or the units go back to the store.
 */
public record CheckoutDetails(
        CheckoutId id,
        StoreId storeId,
        List<CheckoutItemDetails> items,
        Money total,
        boolean pricesChanged,
        DeliveryAddress deliveryAddress,
        Instant expiresAt
) {

    public CheckoutDetails {
        items = List.copyOf(items);
    }
}