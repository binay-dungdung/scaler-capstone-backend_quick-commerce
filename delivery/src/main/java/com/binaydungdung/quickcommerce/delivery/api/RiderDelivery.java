package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;

/**
 * A delivery with the order the rider carries: where it goes, what is in it and whether to collect cash, and the store
 * the rider picks it up from.
 */
public record RiderDelivery(DeliveryDetails delivery, OrderDetails order, DarkStoreDetails store) {
}
