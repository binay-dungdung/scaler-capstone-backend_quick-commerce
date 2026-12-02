package com.binaydungdung.quickcommerce.storenetwork.api;

/** The store that delivers to a location, and how far the location is from it in a straight line. */
public record ServingStore(StoreId storeId, String storeName, int distanceMeters) {
}