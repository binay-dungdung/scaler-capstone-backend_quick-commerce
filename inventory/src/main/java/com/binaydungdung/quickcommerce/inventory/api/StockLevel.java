package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

/** Available is on hand minus reserved. */
public record StockLevel(StoreId storeId, ProductId productId, int onHand, int reserved, int available) {
}