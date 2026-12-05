package com.binaydungdung.quickcommerce.ordering.api;

import java.time.Instant;

/** One step in an order's history: the status it moved to, and when. */
public record OrderStatusChange(OrderStatus status, Instant changedAt) {
}