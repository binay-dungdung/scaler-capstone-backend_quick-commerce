package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.Objects;

public record WriteOffStockCommand(StoreId storeId, ProductId productId, int quantity, WriteOffReason reason) {

    public static final int MAX_QUANTITY = 100_000;

    public WriteOffStockCommand {
        Objects.requireNonNull(storeId, "storeId must not be null");
        Objects.requireNonNull(productId, "productId must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Quantities.require(quantity, MAX_QUANTITY);
    }
}