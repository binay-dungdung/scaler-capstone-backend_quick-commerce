package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

public sealed interface ReceiveStockFailure {

    record UnknownStore(StoreId storeId) implements ReceiveStockFailure {
    }

    /** No active product has the id. */
    record UnknownProduct(ProductId productId) implements ReceiveStockFailure {
    }
}