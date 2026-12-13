package com.binaydungdung.quickcommerce.inventory;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.UUID;

/** Values shared by the inventory tests. */
public final class TestInventory {

    public static final Instant NOW = Instant.parse("2026-12-02T04:30:00Z");

    /** The store operator who records receipts and write-offs. */
    public static final AccountId STAFF = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));

    private TestInventory() {
    }

    public static StoreId newStoreId() {
        return new StoreId(UUID.randomUUID());
    }

    public static ProductId newProductId() {
        return new ProductId(UUID.randomUUID());
    }
}