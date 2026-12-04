package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Each product appears once. The hold lasts holdFor, at most an hour. */
public record ReserveStockCommand(StoreId storeId, List<ReservationItem> items, Duration holdFor) {

    public static final int MAX_ITEMS = 100;
    public static final Duration MAX_HOLD = Duration.ofHours(1);

    public ReserveStockCommand {
        Objects.requireNonNull(storeId, "storeId must not be null");
        Objects.requireNonNull(items, "items must not be null");
        Objects.requireNonNull(holdFor, "holdFor must not be null");
        items = List.copyOf(items);
        if (items.isEmpty() || items.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("items must have 1 to " + MAX_ITEMS + " entries, had " + items.size());
        }
        Set<ProductId> products = new HashSet<>();
        for (ReservationItem item : items) {
            if (!products.add(item.productId())) {
                throw new IllegalArgumentException("product " + item.productId().value() + " appears more than once");
            }
        }
        if (holdFor.isNegative() || holdFor.isZero() || holdFor.compareTo(MAX_HOLD) > 0) {
            throw new IllegalArgumentException("holdFor must be more than zero and at most " + MAX_HOLD);
        }
    }
}