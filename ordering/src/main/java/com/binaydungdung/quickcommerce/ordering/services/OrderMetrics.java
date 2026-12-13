package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;

/**
 * Counts orders as they are placed and move, for the business dashboard. It is told inside the transaction of the
 * change, so it counts only once that transaction commits: a move that rolls back is not counted.
 * <p>
 * ordering.orders.placed counts orders by payment method. ordering.orders.status.changes counts moves by the status
 * moved to and who moved it, so cancellations and their source show there. ordering.orders.delivery.time is the time
 * from placing to delivery, with buckets at the times a quick commerce promise is judged by, and
 * ordering.orders.delivered counts deliveries by whether they came by the promised time.
 */
@Component
public class OrderMetrics implements OrderStatusListener {

    private static final Duration[] DELIVERY_TIME_BUCKETS = {
            Duration.ofMinutes(10), Duration.ofMinutes(15), Duration.ofMinutes(20), Duration.ofMinutes(30),
            Duration.ofMinutes(45), Duration.ofMinutes(60), Duration.ofMinutes(90)
    };

    private final MeterRegistry meters;
    private final Timer deliveryTime;

    public OrderMetrics(MeterRegistry meters) {
        this.meters = meters;
        this.deliveryTime = Timer.builder("ordering.orders.delivery.time")
                .description("Time from placing an order to its delivery")
                .serviceLevelObjectives(DELIVERY_TIME_BUCKETS)
                .minimumExpectedValue(Duration.ofMinutes(1))
                .maximumExpectedValue(Duration.ofHours(3))
                .register(meters);
    }

    @Override
    public void orderStatusChanged(OrderDetails order) {
        afterCommit(() -> count(order));
    }

    private void count(OrderDetails order) {
        List<OrderStatusChange> history = order.history();
        OrderStatusChange last = history.get(history.size() - 1);
        if (history.size() == 1) {
            Counter.builder("ordering.orders.placed")
                    .description("Orders placed, by payment method")
                    .tag("payment_method", order.paymentMethod().name())
                    .register(meters).increment();
            return;
        }
        Counter.builder("ordering.orders.status.changes")
                .description("Orders moved to a status, by the status and by who moved them")
                .tag("status", last.status().name())
                .tag("source", last.source().name())
                .register(meters).increment();
        if (last.status() == OrderStatus.DELIVERED) {
            deliveryTime.record(Duration.between(order.placedAt(), last.changedAt()));
            boolean onTime = order.promisedBy() == null || !last.changedAt().isAfter(order.promisedBy());
            Counter.builder("ordering.orders.delivered")
                    .description("Orders delivered, by whether they came by the time promised at confirmation")
                    .tag("on_time", Boolean.toString(onTime))
                    .register(meters).increment();
        }
    }

    private static void afterCommit(Runnable count) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            count.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                count.run();
            }
        });
    }
}
