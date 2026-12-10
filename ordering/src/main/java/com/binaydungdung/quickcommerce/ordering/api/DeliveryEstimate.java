package com.binaydungdung.quickcommerce.ordering.api;

import java.time.Duration;
import java.util.Objects;

/** deliveryTime is a whole number of minutes. A busy store takes no new checkouts until some orders go out. */
public record DeliveryEstimate(Duration deliveryTime, boolean storeBusy) {

    public DeliveryEstimate {
        Objects.requireNonNull(deliveryTime, "deliveryTime must not be null");
        if (deliveryTime.isNegative()) {
            throw new IllegalArgumentException("deliveryTime must not be negative");
        }
    }
}
