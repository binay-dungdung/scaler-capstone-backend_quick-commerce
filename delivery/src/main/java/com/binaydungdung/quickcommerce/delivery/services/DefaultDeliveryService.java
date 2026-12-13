package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryChangeFailure;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.delivery.api.RiderDelivery;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.api.ServingStoreEstimate;
import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import com.binaydungdung.quickcommerce.delivery.models.Rider;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimate;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimator;
import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Picking up and delivering lock the delivery row first and the order's second, through the ordering module. No
 * other change locks them the other way round: the store packing an order locks the order and then adds a delivery
 * that did not exist, and an order cannot be cancelled once it is packed. Delivering also frees the rider, so it locks
 * the rider's row before the delivery's, as every change that locks both does; a second deliver of the same order
 * waits there, then finds it delivered.
 */
@Service
@Transactional(readOnly = true)
public class DefaultDeliveryService implements DeliveryService {

    private static final Logger log = LoggerFactory.getLogger(DefaultDeliveryService.class);

    private final DeliveryRepository deliveries;
    private final RiderRepository riders;
    private final RiderAssigner riderAssigner;
    private final OrderService orders;
    private final StoreNetworkService stores;
    private final DeliveryEstimator estimator;
    private final Clock clock;

    public DefaultDeliveryService(DeliveryRepository deliveries, RiderRepository riders, RiderAssigner riderAssigner,
                                  OrderService orders, StoreNetworkService stores, DeliveryEstimator estimator,
                                  Clock clock) {
        this.deliveries = deliveries;
        this.riders = riders;
        this.riderAssigner = riderAssigner;
        this.orders = orders;
        this.stores = stores;
        this.estimator = estimator;
        this.clock = clock;
    }

    @Override
    public Optional<RiderDelivery> findCurrentDelivery(AccountId riderId) {
        return deliveries.findActiveByRiderId(riderId.value())
                .map(delivery -> new RiderDelivery(details(delivery),
                        orders.findOrder(new OrderId(delivery.getOrderId())).orElseThrow()));
    }

    @Override
    @Transactional
    public Result<DeliveryDetails, DeliveryChangeFailure> pickUp(AccountId riderId, OrderId orderId) {
        Delivery delivery = deliveries.lockById(orderId.value()).orElse(null);
        if (delivery == null || !riderId.value().equals(delivery.getRiderId())) {
            return Result.failure(new DeliveryChangeFailure.DeliveryNotFound(orderId));
        }
        if (delivery.getStatus() != DeliveryStatus.ASSIGNED) {
            return delivery.getStatus() == DeliveryStatus.PICKED_UP ? Result.success(details(delivery))
                    : notAllowed(delivery, DeliveryStatus.PICKED_UP);
        }
        moveOrder(orderId, OrderStatus.OUT_FOR_DELIVERY, riderId);
        Delivery current = deliveries.lockById(orderId.value()).orElseThrow();
        current.pickUp(clock.instant());
        log.info("Rider {} picked up order {}", riderId.value(), orderId.value());
        return Result.success(details(current));
    }

    @Override
    @Transactional
    public Result<DeliveryDetails, DeliveryChangeFailure> deliver(AccountId riderId, OrderId orderId) {
        riders.lockById(riderId.value());
        Delivery delivery = deliveries.lockById(orderId.value()).orElse(null);
        if (delivery == null || !riderId.value().equals(delivery.getRiderId())) {
            return Result.failure(new DeliveryChangeFailure.DeliveryNotFound(orderId));
        }
        if (delivery.getStatus() != DeliveryStatus.PICKED_UP) {
            return delivery.getStatus() == DeliveryStatus.DELIVERED ? Result.success(details(delivery))
                    : notAllowed(delivery, DeliveryStatus.DELIVERED);
        }
        moveOrder(orderId, OrderStatus.DELIVERED, riderId);
        Instant now = clock.instant();
        Delivery current = deliveries.lockById(orderId.value()).orElseThrow();
        current.deliver(now);
        DeliveryDetails delivered = details(current);
        log.info("Rider {} delivered order {}", riderId.value(), orderId.value());
        if (riders.changeStatus(riderId.value(), RiderStatus.ON_DELIVERY, RiderStatus.AVAILABLE, now) == 1) {
            riderAssigner.assign(delivered.storeId().value());
        }
        return Result.success(delivered);
    }

    /**
     * The order moves with its delivery. The ordering module refusing the move means the two disagree, which no
     * request can fix, so it is an error that undoes the transaction.
     */
    private void moveOrder(OrderId orderId, OrderStatus status, AccountId riderId) {
        Result<OrderDetails, OrderChangeFailure> moved = orders.changeStatusForRider(orderId, status, riderId);
        if (moved instanceof Result.Failure<OrderDetails, OrderChangeFailure> failure) {
            throw new IllegalStateException("order " + orderId.value() + " could not move to " + status + ": "
                    + failure.reason());
        }
    }

    @Override
    public List<DeliveryDetails> listActiveDeliveries(StoreId storeId) {
        return deliveries.findActiveByStoreId(storeId.value()).stream()
                .map(DefaultDeliveryService::details)
                .toList();
    }

    @Override
    public Optional<DeliveryTracking> trackDelivery(AccountId customerId, OrderId orderId) {
        if (orders.findOrder(customerId, orderId).isEmpty()) {
            return Optional.empty();
        }
        return deliveries.findById(orderId.value()).map(this::tracking);
    }

    @Override
    public Result<ServingStoreEstimate, ServiceabilityFailure> estimateDelivery(GeoPoint destination) {
        return stores.findServingStore(destination).fold(serving -> {
            DeliveryEstimate estimate = estimator.estimate(serving.storeId(), destination);
            return Result.success(new ServingStoreEstimate(serving.storeId(), serving.storeName(),
                    estimate.deliveryTime(), estimate.storeBusy()));
        }, Result::failure);
    }

    private DeliveryTracking tracking(Delivery delivery) {
        if (delivery.getStatus() != DeliveryStatus.PICKED_UP) {
            return new DeliveryTracking(details(delivery), null, null);
        }
        Rider rider = riders.findById(delivery.getRiderId()).orElse(null);
        if (rider == null || rider.getLocatedAt() == null || rider.getLocatedAt().isBefore(delivery.getAssignedAt())) {
            return new DeliveryTracking(details(delivery), null, null);
        }
        return new DeliveryTracking(details(delivery), new GeoPoint(rider.getLastLatitude(), rider.getLastLongitude()),
                rider.getLocatedAt());
    }

    private static Result<DeliveryDetails, DeliveryChangeFailure> notAllowed(Delivery delivery, DeliveryStatus to) {
        return Result.failure(new DeliveryChangeFailure.NotAllowed(new OrderId(delivery.getOrderId()),
                delivery.getStatus(), to));
    }

    static DeliveryDetails details(Delivery delivery) {
        return new DeliveryDetails(new OrderId(delivery.getOrderId()), new StoreId(delivery.getStoreId()),
                delivery.getStatus(), delivery.getRiderId() == null ? null : new AccountId(delivery.getRiderId()),
                delivery.getPackedAt(), delivery.getAssignedAt(), delivery.getPickedUpAt(), delivery.getDeliveredAt());
    }
}
