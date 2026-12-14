package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.events.DeliveryEventPublisher;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Starts the delivery of an order the store has packed, in the ordering module's transaction, so no packed order is
 * ever left without one, and gives it to a free rider at once when the store has one.
 */
@Component
public class DeliveryOrderListener implements OrderStatusListener {

    private static final Logger log = LoggerFactory.getLogger(DeliveryOrderListener.class);

    private final DeliveryRepository deliveries;
    private final RiderAssigner riderAssigner;
    private final DeliveryEventPublisher deliveryEvents;
    private final OrderService orders;
    private final Clock clock;

    public DeliveryOrderListener(DeliveryRepository deliveries, RiderAssigner riderAssigner,
                                 DeliveryEventPublisher deliveryEvents, OrderService orders, Clock clock) {
        this.deliveries = deliveries;
        this.riderAssigner = riderAssigner;
        this.deliveryEvents = deliveryEvents;
        this.orders = orders;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void orderStatusChanged(OrderDetails order) {
        if (order.status() != OrderStatus.PACKED) {
            return;
        }
        UUID customerId = orders.findCustomer(order.id()).orElseThrow(() ->
                new IllegalStateException("Order " + order.id().value() + " has no customer")).value();
        if (deliveries.insertIfAbsent(order.id().value(), order.storeId().value(), customerId, clock.instant()) == 1) {
            log.info("Order {} is packed and waits for a rider at store {}", order.id().value(),
                    order.storeId().value());
            deliveryEvents.deliveryChanged(deliveries.findById(order.id().value()).orElseThrow(), null);
            riderAssigner.assign(order.storeId().value());
        }
    }
}
