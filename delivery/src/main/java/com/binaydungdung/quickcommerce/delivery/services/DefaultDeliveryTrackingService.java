package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import com.binaydungdung.quickcommerce.delivery.models.Rider;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * The delivery row says whose order it is, so the check that the caller may see it needs no other module. The rider's
 * point is shown only while the order is picked up, and only when the rider sent it after being given the order, so
 * a customer never sees where the rider was on an earlier trip.
 */
@Service
@Transactional(readOnly = true)
public class DefaultDeliveryTrackingService implements DeliveryTrackingService {

    private final DeliveryRepository deliveries;
    private final RiderRepository riders;

    public DefaultDeliveryTrackingService(DeliveryRepository deliveries, RiderRepository riders) {
        this.deliveries = deliveries;
        this.riders = riders;
    }

    @Override
    public Optional<DeliveryTracking> trackDelivery(AccountId customerId, OrderId orderId) {
        return deliveries.findByOrderIdAndCustomerId(orderId.value(), customerId.value()).map(this::tracking);
    }

    @Override
    public Optional<DeliveryDetails> findRiderDelivery(AccountId riderId) {
        return deliveries.findActiveByRiderId(riderId.value()).map(DefaultDeliveryService::details);
    }

    private DeliveryTracking tracking(Delivery delivery) {
        if (delivery.getStatus() != DeliveryStatus.PICKED_UP) {
            return new DeliveryTracking(DefaultDeliveryService.details(delivery), null, null);
        }
        Rider rider = riders.findById(delivery.getRiderId()).orElse(null);
        if (rider == null || rider.getLocatedAt() == null || rider.getLocatedAt().isBefore(delivery.getAssignedAt())) {
            return new DeliveryTracking(DefaultDeliveryService.details(delivery), null, null);
        }
        return new DeliveryTracking(DefaultDeliveryService.details(delivery),
                new GeoPoint(rider.getLastLatitude(), rider.getLastLongitude()), rider.getLocatedAt());
    }
}
