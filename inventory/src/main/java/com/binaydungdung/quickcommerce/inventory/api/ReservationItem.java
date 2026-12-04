package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;

import java.util.Objects;

public record ReservationItem(ProductId productId, int quantity) {

    public static final int MAX_QUANTITY = 1000;

    public ReservationItem {
        Objects.requireNonNull(productId, "productId must not be null");
        Quantities.require(quantity, MAX_QUANTITY);
    }
}