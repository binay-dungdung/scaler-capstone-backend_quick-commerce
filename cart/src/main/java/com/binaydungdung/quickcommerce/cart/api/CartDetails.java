package com.binaydungdung.quickcommerce.cart.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.math.BigDecimal;
import java.util.List;

/**
 * Items come in the order they were first added. The total counts only items that can be bought now: their product is
 * still sold and the store is not out of it. storeId is null when the customer has no cart.
 */
public record CartDetails(
        StoreId storeId,
        List<CartItemDetails> items,
        Money total,
        boolean pricesChanged,
        boolean hasUnavailableItems
) {

    public CartDetails {
        items = List.copyOf(items);
    }

    public static CartDetails none() {
        return new CartDetails(null, List.of(), Money.inr(BigDecimal.ZERO), false, false);
    }
}