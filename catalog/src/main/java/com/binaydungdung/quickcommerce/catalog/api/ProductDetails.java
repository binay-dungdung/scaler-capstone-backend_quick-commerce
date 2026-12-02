package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.time.Instant;

/** Brand and description are null when the product has none. */
public record ProductDetails(
        ProductId id,
        String name,
        String brand,
        String description,
        String packSize,
        CategoryId categoryId,
        Money mrp,
        Money price,
        int maxPerOrder,
        Instant createdAt
) {
}