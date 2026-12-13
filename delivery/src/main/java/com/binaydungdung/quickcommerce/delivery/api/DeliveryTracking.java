package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;

import java.time.Instant;

/**
 * What the customer sees of their order's delivery. riderLocation is where the rider last said they were, and is
 * shown only while the rider has the order and only when the rider reported it after being given the order; otherwise
 * it and riderLocatedAt are null.
 */
public record DeliveryTracking(DeliveryDetails delivery, GeoPoint riderLocation, Instant riderLocatedAt) {
}
