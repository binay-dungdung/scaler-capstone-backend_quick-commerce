package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.configs.DeliveryProperties;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimate;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimator;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoMath;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Set;

/**
 * The orders the store still has to pack or hand over go out in rounds, one order for each rider on a shift per round.
 * A new order waits for the rounds ahead of it, then is packed and ridden to the customer:
 * packTime + roundTrip * (open orders / riders on shift) + distance / riderSpeed, rounded up to whole minutes. With
 * no rider on a shift the store counts as having one, who is on the way.
 *
 * <p>The store is busy once its open orders reach its capacity: baseOrders + ordersPerRider * riders on shift. Both
 * counts are read without locks, so two checkouts at the same moment can take a store one order past its capacity;
 * the capacity is a limit on how late orders get, not on stock, and one order more changes little.
 */
@Component
@Transactional(readOnly = true)
public class DefaultDeliveryEstimator implements DeliveryEstimator {

    private static final Set<RiderStatus> ON_SHIFT = EnumSet.of(RiderStatus.AVAILABLE, RiderStatus.ON_DELIVERY);
    private static final double METERS_PER_KM = 1000.0;
    private static final double SECONDS_PER_HOUR = 3600.0;

    private final StoreNetworkService stores;
    private final OrderService orders;
    private final RiderRepository riders;
    private final DeliveryProperties.Estimate estimate;
    private final DeliveryProperties.Capacity capacity;

    public DefaultDeliveryEstimator(StoreNetworkService stores, OrderService orders, RiderRepository riders,
                                    DeliveryProperties properties) {
        this.stores = stores;
        this.orders = orders;
        this.riders = riders;
        this.estimate = properties.estimate();
        this.capacity = properties.capacity();
    }

    @Override
    public DeliveryEstimate estimate(StoreId storeId, GeoPoint destination) {
        DarkStoreDetails store = stores.findDarkStore(storeId)
                .orElseThrow(() -> new IllegalArgumentException("no store " + storeId.value()));
        long openOrders = orders.countOpenOrders(storeId);
        long onShift = riders.countByStoreIdAndStatusIn(storeId.value(), ON_SHIFT);

        long roundsAhead = openOrders / Math.max(onShift, 1);
        double rideSeconds = GeoMath.distanceMeters(store.location(), destination) / METERS_PER_KM
                / estimate.riderSpeedKmph() * SECONDS_PER_HOUR;
        Duration deliveryTime = roundUpToMinutes(estimate.packTime()
                .plus(estimate.roundTrip().multipliedBy(roundsAhead))
                .plusSeconds((long) Math.ceil(rideSeconds)));
        boolean busy = openOrders >= capacity.baseOrders() + capacity.ordersPerRider() * onShift;
        return new DeliveryEstimate(deliveryTime, busy);
    }

    private static Duration roundUpToMinutes(Duration duration) {
        long minutes = duration.toMinutes();
        return Duration.ofMinutes(duration.equals(Duration.ofMinutes(minutes)) ? minutes : minutes + 1);
    }
}
