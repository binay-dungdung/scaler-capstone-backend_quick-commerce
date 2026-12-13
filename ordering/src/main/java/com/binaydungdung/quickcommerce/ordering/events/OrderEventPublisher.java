package com.binaydungdung.quickcommerce.ordering.events;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Publishes {@link OrderStatusChanged} each time an order is placed or moves, from inside the transaction of the
 * change, so the event goes to the outbox with it. Work that does not have to happen in that transaction, such as
 * emailing the customer, reads these events from Kafka instead of being a listener here.
 */
@Component
public class OrderEventPublisher implements OrderStatusListener {

    private final OrderRepository orders;
    private final DomainEventPublisher events;

    public OrderEventPublisher(OrderRepository orders, DomainEventPublisher events) {
        this.orders = orders;
        this.events = events;
    }

    @Override
    public void orderStatusChanged(OrderDetails order) {
        UUID accountId = orders.findAccountId(order.id().value()).orElseThrow(() ->
                new IllegalStateException("Order " + order.id().value() + " changed but cannot be found"));
        events.publish(OrderStatusChanged.of(order, accountId));
    }
}
