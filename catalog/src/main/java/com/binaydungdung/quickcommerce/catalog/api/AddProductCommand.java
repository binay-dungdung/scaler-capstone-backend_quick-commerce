package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

/** Brand and description may be null. */
public record AddProductCommand(
        String name,
        String brand,
        String description,
        String packSize,
        CategoryId categoryId,
        Money mrp,
        Money price,
        int maxPerOrder
) {
}