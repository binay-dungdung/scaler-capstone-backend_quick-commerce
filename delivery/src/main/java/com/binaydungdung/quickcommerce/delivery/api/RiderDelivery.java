package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;

/** A delivery with the order the rider carries: where it goes, what is in it and whether to collect cash. */
public record RiderDelivery(DeliveryDetails delivery, OrderDetails order) {
}
