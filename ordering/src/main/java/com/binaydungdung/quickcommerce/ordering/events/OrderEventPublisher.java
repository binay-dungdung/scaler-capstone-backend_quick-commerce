package com.binaydungdung.quickcommerce.ordering.events;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Publishes {@link OrderStatusChanged} each time an order is placed or moves, from inside the transaction of the
 * change, so the event goes to the outbox with it. Work that does not have to happen in that transaction, such as
 * emailing the customer, reads these events from Kafka instead of being a listener here. A move made by a person,
 * the customer cancelling or store staff or a rider moving it on, is also written to the audit log; placing an order
 * and moves made by its payment are not, since the order's own history already says all there is.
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
        List<OrderStatusChange> history = order.history();
        OrderStatusChange last = history.get(history.size() - 1);
        if (history.size() > 1 && last.source() != StatusChangeSource.PAYMENT && last.changedBy() != null) {
            events.publish(AuditRecorded.byAccount(last.changedBy().value(), "order.status-changed",
                    AuditTarget.of("order", order.id().value()), Map.of(
                            "from", history.get(history.size() - 2).status().name(),
                            "to", last.status().name(),
                            "source", last.source().name()), last.changedAt()));
        }
    }
}
