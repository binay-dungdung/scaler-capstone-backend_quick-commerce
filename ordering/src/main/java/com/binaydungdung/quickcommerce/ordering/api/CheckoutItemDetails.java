package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

/** price is today's price, the one the order will have. priceChanged says it differs from the price in the cart. */
public record CheckoutItemDetails(
        ProductId productId,
        String name,
        String packSize,
        int quantity,
        Money price,
        Money lineTotal,
        boolean priceChanged
) {
}