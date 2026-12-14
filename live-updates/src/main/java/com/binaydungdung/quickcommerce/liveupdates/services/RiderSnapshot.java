package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;

/** What a rider's stream starts with: the delivery they have now, or null between orders. */
public record RiderSnapshot(DeliveryDetails delivery) {
}
