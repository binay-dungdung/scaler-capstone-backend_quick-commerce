package com.binaydungdung.quickcommerce.search.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

/**
 * One product a search found. Brand is null when the product has none. inStock says whether the customer's store has
 * units available, and is null when no store was given.
 */
public record FoundProduct(ProductId id, String name, String brand, String packSize, Money mrp, Money price,
                           Boolean inStock) {
}
