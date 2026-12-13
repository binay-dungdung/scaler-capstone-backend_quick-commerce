package com.binaydungdung.quickcommerce.cart.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

/**
 * price is today's price and priceWhenAdded the price when the customer last set this item. price, lineTotal and
 * maxPerOrder are null when the product is no longer sold; name and pack size are then the ones it had when added.
 */
public record CartItemDetails(
        ProductId productId,
        String name,
        String packSize,
        int quantity,
        Integer maxPerOrder,
        Money price,
        Money priceWhenAdded,
        Money lineTotal,
        ItemAvailability availability
) {

    public boolean canBeBought() {
        return availability == ItemAvailability.IN_STOCK || availability == ItemAvailability.FEW_LEFT;
    }

    public boolean priceChanged() {
        return price != null && !price.equals(priceWhenAdded);
    }
}