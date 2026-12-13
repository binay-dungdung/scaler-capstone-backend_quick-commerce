package com.binaydungdung.quickcommerce.cart;

import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Values shared by the cart tests. */
public final class TestCart {

    public static final Instant NOW = Instant.parse("2026-12-04T04:30:00Z");

    private TestCart() {
    }

    public static AccountId newAccountId() {
        return new AccountId(UUID.randomUUID());
    }

    public static StoreId newStoreId() {
        return new StoreId(UUID.randomUUID());
    }

    public static Money rupees(String amount) {
        return Money.inr(new BigDecimal(amount));
    }

    /** An active product with the price and per-order limit, as the catalog would return it. */
    public static ProductDetails product(String name, String price, int maxPerOrder) {
        return new ProductDetails(new ProductId(UUID.randomUUID()), name, null, null, "500 ml",
                new CategoryId(UUID.randomUUID()), rupees("100"), rupees(price), maxPerOrder, NOW);
    }
}