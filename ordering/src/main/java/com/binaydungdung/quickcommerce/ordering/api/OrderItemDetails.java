package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

/** Name, pack size and price are the ones the product had at checkout; later catalog changes do not touch them. */
public record OrderItemDetails(
        ProductId productId,
        String name,
        String packSize,
        int quantity,
        Money price,
        Money lineTotal
) {
}