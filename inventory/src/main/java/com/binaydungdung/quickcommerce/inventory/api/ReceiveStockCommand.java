package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.Objects;

/** recordedBy is the store operator or platform admin who records the receipt. */
public record ReceiveStockCommand(StoreId storeId, ProductId productId, int quantity, AccountId recordedBy) {

    public static final int MAX_QUANTITY = 100_000;

    public ReceiveStockCommand {
        Objects.requireNonNull(storeId, "storeId must not be null");
        Objects.requireNonNull(productId, "productId must not be null");
        Objects.requireNonNull(recordedBy, "recordedBy must not be null");
        Quantities.require(quantity, MAX_QUANTITY);
    }
}