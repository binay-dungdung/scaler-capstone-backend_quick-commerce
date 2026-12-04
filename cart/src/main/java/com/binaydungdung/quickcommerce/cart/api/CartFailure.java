package com.binaydungdung.quickcommerce.cart.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

public sealed interface CartFailure {

    /** No active store has the id. */
    record UnknownStore(StoreId storeId) implements CartFailure {
    }

    /** No active product has the id. */
    record UnknownProduct(ProductId productId) implements CartFailure {
    }

    record AboveMaxPerOrder(ProductId productId, int maxPerOrder) implements CartFailure {
    }

    /** The cart already has maxItems different products. */
    record CartFull(int maxItems) implements CartFailure {
    }
}