package com.binaydungdung.quickcommerce.inventory;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.UUID;

/** Values shared by the inventory tests. */
public final class TestInventory {

    public static final Instant NOW = Instant.parse("2026-12-02T04:30:00Z");

    private TestInventory() {
    }

    public static StoreId newStoreId() {
        return new StoreId(UUID.randomUUID());
    }

    public static ProductId newProductId() {
        return new ProductId(UUID.randomUUID());
    }
}