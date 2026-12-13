package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

/** What a product list shows for each product. Brand is null when the product has none. */
public record ProductSummary(ProductId id, String name, String brand, String packSize, Money mrp, Money price) {
}