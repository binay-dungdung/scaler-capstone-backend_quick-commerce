package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgress;

/** What a customer's stream starts with: the order as it is now, and its delivery, or null before it is packed. */
public record OrderSnapshot(OrderProgress order, DeliveryTracking delivery) {
}
