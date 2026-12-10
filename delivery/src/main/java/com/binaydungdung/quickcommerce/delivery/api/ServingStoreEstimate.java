package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Duration;

/**
 * The store that delivers to a location now and how long an order placed now would take to get there. A busy store
 * takes no checkouts until some of its orders go out.
 */
public record ServingStoreEstimate(StoreId storeId, String storeName, Duration deliveryTime, boolean storeBusy) {
}
