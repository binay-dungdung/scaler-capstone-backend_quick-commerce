package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;

import java.util.Objects;

/** Where the order goes: the address the rider reads, and the point the store was chosen for. */
public record DeliveryAddress(String text, GeoPoint location) {

    public static final int MAX_TEXT_LENGTH = 300;

    public DeliveryAddress {
        Objects.requireNonNull(text, "text must not be null");
        Objects.requireNonNull(location, "location must not be null");
        text = text.strip();
        if (text.isEmpty() || text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("text must have 1 to " + MAX_TEXT_LENGTH + " characters");
        }
    }
}