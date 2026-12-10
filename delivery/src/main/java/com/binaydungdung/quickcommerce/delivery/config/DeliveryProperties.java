package com.binaydungdung.quickcommerce.delivery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Every interval, the rider assignment gives each store's waiting deliveries to its free riders, catching the ones
 * that the change which freed a rider or packed an order could not see.
 */
@ConfigurationProperties("delivery")
public record DeliveryProperties(RiderAssignment riderAssignment) {

    public DeliveryProperties {
        riderAssignment = riderAssignment == null ? new RiderAssignment(null) : riderAssignment;
    }

    public record RiderAssignment(Duration interval) {

        public RiderAssignment {
            interval = interval == null ? Duration.ofSeconds(15) : interval;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("delivery.rider-assignment.interval must be positive");
            }
        }
    }
}
