package com.binaydungdung.quickcommerce.ordering.api;

/** newlyPlaced is false when the checkout had already become this order, as when a client sends its request again. */
public record PlacedOrder(OrderDetails order, boolean newlyPlaced) {
}