package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;

import java.util.List;

public sealed interface ReserveStockFailure {

    /** The store has too few units of these items. Nothing was reserved. */
    record NotEnoughStock(List<Shortage> shortages) implements ReserveStockFailure {
    }

    /** available is how many units the store had when the reservation failed. */
    record Shortage(ProductId productId, int requested, int available) {
    }
}