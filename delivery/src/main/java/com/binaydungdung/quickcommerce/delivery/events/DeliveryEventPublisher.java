package com.binaydungdung.quickcommerce.delivery.events;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Publishes {@link DeliveryStatusChanged} from inside the transaction that changed the delivery, so it goes to the
 * outbox with the change. Live updates read these events to tell riders about new orders and customers about their
 * rider.
 */
@Component
public class DeliveryEventPublisher {

    private final DomainEventPublisher events;
    private final Clock clock;

    public DeliveryEventPublisher(DomainEventPublisher events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    /** The delivery as it is after the change; previousRiderId is the rider the change took the order from, or null. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deliveryChanged(Delivery delivery, UUID previousRiderId) {
        events.publish(new DeliveryStatusChanged(UUID.randomUUID(), clock.instant(), delivery.getOrderId(),
                Optional.empty(), delivery.getOrderId(), delivery.getStoreId(), delivery.getCustomerId(),
                delivery.getStatus(), delivery.getRiderId(), previousRiderId, delivery.getPackedAt(),
                delivery.getAssignedAt(), delivery.getPickedUpAt(), delivery.getDeliveredAt(), delivery.getVersion()));
    }
}
