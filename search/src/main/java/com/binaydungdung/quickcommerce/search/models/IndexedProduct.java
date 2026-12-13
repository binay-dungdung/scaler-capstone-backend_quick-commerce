package com.binaydungdung.quickcommerce.search.models;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * The part of a product document in the search index that a search reads back. Prices are in the currency's main unit.
 * inStockAt lists the stores that have units available; it is null on a product no store has had.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IndexedProduct(
        UUID productId,
        String name,
        String brand,
        String packSize,
        BigDecimal mrp,
        BigDecimal price,
        String currency,
        List<String> inStockAt
) {

    /** The fields a search reads, so the rest of the document is not sent back. */
    public static final List<String> FIELDS =
            List.of("productId", "name", "brand", "packSize", "mrp", "price", "currency", "inStockAt");

    public boolean inStockAt(UUID storeId) {
        return inStockAt != null && inStockAt.contains(storeId.toString());
    }
}
