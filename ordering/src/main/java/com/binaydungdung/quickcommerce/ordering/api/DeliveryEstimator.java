package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

/**
 * How long an order from the store to the destination would take to arrive now, and whether the store has more orders
 * than it can deliver soon. The delivery module provides it, since it knows the store's riders; without it checkouts
 * show no time and no store is ever busy.
 */
public interface DeliveryEstimator {

    DeliveryEstimate estimate(StoreId storeId, GeoPoint destination);
}
