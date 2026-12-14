package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import com.binaydungdung.quickcommerce.delivery.models.Rider;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.messaging.api.DirectEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Reads the rider and their current delivery, then publishes, with no transaction open while Kafka is called. The
 * fallback write is the same conditional update the stream's consumer makes, so a point written both ways, or late,
 * never replaces a newer one. Counter delivery.rider.locations.kept.directly counts points kept without Kafka. It
 * uses only the delivery tables and Kafka, so the tracking server can run it without the rest of the module.
 */
@Service
public class DefaultRiderLocationService implements RiderLocationService {

    private final RiderRepository riders;
    private final DeliveryRepository deliveries;
    private final DirectEventPublisher publisher;
    private final Clock clock;
    private final Counter keptDirectly;

    public DefaultRiderLocationService(RiderRepository riders, DeliveryRepository deliveries,
                                       DirectEventPublisher publisher, Clock clock, MeterRegistry meters) {
        this.riders = riders;
        this.deliveries = deliveries;
        this.publisher = publisher;
        this.clock = clock;
        this.keptDirectly = Counter.builder("delivery.rider.locations.kept.directly")
                .description("Rider locations kept without Kafka, because Kafka did not take them").register(meters);
    }

    @Override
    public boolean shareLocation(AccountId accountId, GeoPoint location) {
        Optional<Rider> rider = riders.findById(accountId.value());
        if (rider.isEmpty()) {
            return false;
        }
        Instant now = clock.instant();
        RiderLocationRecorded event = RiderLocationRecorded.of(accountId.value(), rider.get().getStoreId(),
                deliveries.findActiveByRiderId(accountId.value()).map(Delivery::getOrderId).orElse(null),
                location.latitude(), location.longitude(), now);
        if (!publisher.publish(event)) {
            keptDirectly.increment();
            keepLocation(accountId, location, now);
        }
        return true;
    }

    @Override
    public boolean keepLocation(AccountId accountId, GeoPoint location, Instant at) {
        return riders.recordLocation(accountId.value(), location.latitude(), location.longitude(), at) == 1;
    }
}
