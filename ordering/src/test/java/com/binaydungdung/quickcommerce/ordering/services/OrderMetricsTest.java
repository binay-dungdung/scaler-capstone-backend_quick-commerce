package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class OrderMetricsTest {

    private static final Instant PLACED_AT = Instant.parse("2026-12-13T10:00:00Z");
    private static final AccountId RIDER = new AccountId(UUID.randomUUID());

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final OrderMetrics metrics = new OrderMetrics(meters);

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void orderStatusChangedWhenPlacedShouldCountByPaymentMethod() {
        metrics.orderStatusChanged(order(PaymentMethod.ONLINE, null,
                change(OrderStatus.PAYMENT_PENDING, PLACED_AT, StatusChangeSource.CUSTOMER)));

        assertThat(meters.counter("ordering.orders.placed", "payment_method", "ONLINE").count()).isOne();
        assertThat(meters.find("ordering.orders.status.changes").counters()).isEmpty();
    }

    @Test
    void orderStatusChangedWhenMovedShouldCountByStatusAndSource() {
        metrics.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, null,
                change(OrderStatus.CONFIRMED, PLACED_AT, StatusChangeSource.CUSTOMER),
                change(OrderStatus.CANCELLED, PLACED_AT.plusSeconds(60), StatusChangeSource.STORE)));

        assertThat(meters.counter("ordering.orders.status.changes", "status", "CANCELLED", "source", "STORE")
                .count()).isOne();
        assertThat(meters.find("ordering.orders.placed").counters()).isEmpty();
    }

    @Test
    void orderStatusChangedWhenDeliveredByPromisedTimeShouldRecordTimeAndOnTime() {
        Instant deliveredAt = PLACED_AT.plusSeconds(14 * 60);

        metrics.orderStatusChanged(delivered(PLACED_AT.plusSeconds(15 * 60), deliveredAt));

        assertThat(meters.timer("ordering.orders.delivery.time").count()).isOne();
        assertThat(meters.timer("ordering.orders.delivery.time").totalTime(TimeUnit.MINUTES)).isEqualTo(14);
        assertThat(meters.counter("ordering.orders.delivered", "on_time", "true").count()).isOne();
    }

    @Test
    void orderStatusChangedWhenDeliveredAfterPromisedTimeShouldCountLate() {
        metrics.orderStatusChanged(delivered(PLACED_AT.plusSeconds(15 * 60), PLACED_AT.plusSeconds(16 * 60)));

        assertThat(meters.counter("ordering.orders.delivered", "on_time", "false").count()).isOne();
    }

    @Test
    void orderStatusChangedInTransactionShouldCountOnlyAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        metrics.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, null,
                change(OrderStatus.CONFIRMED, PLACED_AT, StatusChangeSource.CUSTOMER)));

        assertThat(meters.find("ordering.orders.placed").counters()).isEmpty();
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(TransactionSynchronization::afterCommit);
        assertThat(meters.counter("ordering.orders.placed", "payment_method", "CASH_ON_DELIVERY").count()).isOne();
    }

    @Test
    void orderStatusChangedWhenTransactionRollsBackShouldNotCount() {
        TransactionSynchronizationManager.initSynchronization();

        metrics.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, null,
                change(OrderStatus.CONFIRMED, PLACED_AT, StatusChangeSource.CUSTOMER)));
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertThat(meters.find("ordering.orders.placed").counters()).isEmpty();
    }

    private static OrderDetails delivered(Instant promisedBy, Instant deliveredAt) {
        return order(PaymentMethod.CASH_ON_DELIVERY, promisedBy,
                change(OrderStatus.CONFIRMED, PLACED_AT, StatusChangeSource.CUSTOMER),
                change(OrderStatus.OUT_FOR_DELIVERY, deliveredAt.minusSeconds(300), StatusChangeSource.RIDER),
                change(OrderStatus.DELIVERED, deliveredAt, StatusChangeSource.RIDER));
    }

    private static OrderStatusChange change(OrderStatus status, Instant at, StatusChangeSource source) {
        return new OrderStatusChange(status, at, source, source == StatusChangeSource.RIDER ? RIDER : null);
    }

    private static OrderDetails order(PaymentMethod method, Instant promisedBy, OrderStatusChange... history) {
        List<OrderStatusChange> changes = new ArrayList<>(List.of(history));
        return new OrderDetails(new OrderId(UUID.randomUUID()), null, changes.get(changes.size() - 1).status(),
                List.of(), null, method, null, PLACED_AT, promisedBy, changes, null);
    }
}
