package com.binaydungdung.quickcommerce.delivery.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Every interval, the rider assignment gives each store's waiting deliveries to its free riders, catching the ones
 * that the change which freed a rider or packed an order could not see. The estimate and the capacity say how long a
 * new order would take to arrive and how many open orders a store takes before it stops taking checkouts.
 */
@ConfigurationProperties("delivery")
public record DeliveryProperties(RiderAssignment riderAssignment, Estimate estimate, Capacity capacity) {

    public DeliveryProperties {
        riderAssignment = riderAssignment == null ? new RiderAssignment(null) : riderAssignment;
        estimate = estimate == null ? new Estimate(null, null, null) : estimate;
        capacity = capacity == null ? new Capacity(null, null) : capacity;
    }

    public record RiderAssignment(Duration interval) {

        public RiderAssignment {
            interval = interval == null ? Duration.ofSeconds(15) : interval;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("delivery.rider-assignment.interval must be positive");
            }
        }
    }

    /**
     * packTime is how long the store takes to pick and pack an order, roundTrip how long a rider takes to deliver one
     * and come back, and riderSpeedKmph how fast a rider rides, for the way from the store to the customer.
     */
    public record Estimate(Duration packTime, Duration roundTrip, Integer riderSpeedKmph) {

        public Estimate {
            packTime = packTime == null ? Duration.ofMinutes(5) : packTime;
            roundTrip = roundTrip == null ? Duration.ofMinutes(20) : roundTrip;
            riderSpeedKmph = riderSpeedKmph == null ? 15 : riderSpeedKmph;
            if (packTime.isNegative()) {
                throw new IllegalArgumentException("delivery.estimate.pack-time must not be negative");
            }
            if (roundTrip.isNegative() || roundTrip.isZero()) {
                throw new IllegalArgumentException("delivery.estimate.round-trip must be positive");
            }
            if (riderSpeedKmph < 1 || riderSpeedKmph > 100) {
                throw new IllegalArgumentException("delivery.estimate.rider-speed-kmph must be between 1 and 100");
            }
        }
    }

    /**
     * A store takes open orders up to baseOrders plus ordersPerRider for each rider on a shift. baseOrders lets a store
     * whose riders have not started yet take its first orders, which it packs while they arrive.
     */
    public record Capacity(Integer baseOrders, Integer ordersPerRider) {

        public Capacity {
            baseOrders = baseOrders == null ? 10 : baseOrders;
            ordersPerRider = ordersPerRider == null ? 2 : ordersPerRider;
            if (baseOrders < 0) {
                throw new IllegalArgumentException("delivery.capacity.base-orders must not be negative");
            }
            if (ordersPerRider < 0) {
                throw new IllegalArgumentException("delivery.capacity.orders-per-rider must not be negative");
            }
            if (baseOrders == 0 && ordersPerRider == 0) {
                throw new IllegalArgumentException("delivery.capacity must let a store take some orders");
            }
        }
    }
}
