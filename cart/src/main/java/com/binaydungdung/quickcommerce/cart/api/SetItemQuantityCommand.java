package com.binaydungdung.quickcommerce.cart.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.Objects;

/** quantity is the new total for the product, not an amount to add, so sending the same command twice is safe. */
public record SetItemQuantityCommand(AccountId accountId, StoreId storeId, ProductId productId, int quantity) {

    /** No product allows more per order than this; each product's own limit can be lower. */
    public static final int MAX_QUANTITY = 50;

    public SetItemQuantityCommand {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(storeId, "storeId must not be null");
        Objects.requireNonNull(productId, "productId must not be null");
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new IllegalArgumentException("quantity must be 1 to " + MAX_QUANTITY + ", was " + quantity);
        }
    }
}