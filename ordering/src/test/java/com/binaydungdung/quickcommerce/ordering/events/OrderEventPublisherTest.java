package com.binaydungdung.quickcommerce.ordering.events;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newProductId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderEventPublisherTest {

    private static final OrderId ORDER = new OrderId(UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"));
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final AccountId STAFF = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    private final OrderRepository orders = mock(OrderRepository.class);
    private final DomainEventPublisher events = mock(DomainEventPublisher.class);
    private final OrderEventPublisher publisher = new OrderEventPublisher(orders, events);

    @Test
    void orderStatusChangedShouldPublishWholeOrderAsItIsAfterTheChange() {
        when(orders.findAccountId(ORDER.value())).thenReturn(Optional.of(BINAY.value()));
        OrderItemDetails milk = new OrderItemDetails(newProductId(), "Toned Milk", "500 ml", 2, rupees("28"),
                rupees("56"));
        OrderStatusChange placed = new OrderStatusChange(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER,
                BINAY);
        OrderStatusChange picking = new OrderStatusChange(OrderStatus.PICKING, NOW.plusSeconds(90),
                StatusChangeSource.STORE, STAFF);

        publisher.orderStatusChanged(new OrderDetails(ORDER, STORE, OrderStatus.PICKING, List.of(milk), rupees("56"),
                PaymentMethod.CASH_ON_DELIVERY, HOME, NOW, NOW.plus(Duration.ofMinutes(14)),
                List.of(placed, picking), null));

        OrderStatusChanged event = published();
        assertThat(event.topic()).isEqualTo("ordering.order-events");
        assertThat(event.key()).isEqualTo(ORDER.value().toString());
        assertThat(event.correlationId()).isEqualTo(ORDER.value());
        assertThat(event.causationId()).isEmpty();
        assertThat(event.occurredAt()).isEqualTo(NOW.plusSeconds(90));
        assertThat(event.orderId()).isEqualTo(ORDER.value());
        assertThat(event.accountId()).isEqualTo(BINAY.value());
        assertThat(event.storeId()).isEqualTo(STORE.value());
        assertThat(event.status()).isEqualTo(OrderStatus.PICKING);
        assertThat(event.previousStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(event.source()).isEqualTo(StatusChangeSource.STORE);
        assertThat(event.changedBy()).isEqualTo(STAFF.value());
        assertThat(event.paymentMethod()).isEqualTo(PaymentMethod.CASH_ON_DELIVERY);
        assertThat(event.total()).isEqualTo(new BigDecimal("56.00"));
        assertThat(event.currency()).isEqualTo("INR");
        assertThat(event.items()).containsExactly(new OrderStatusChanged.Item(milk.productId().value(), "Toned Milk",
                "500 ml", 2, new BigDecimal("28.00"), new BigDecimal("56.00")));
        assertThat(event.deliveryAddress()).isEqualTo(HOME.text());
        assertThat(event.deliveryLatitude()).isEqualTo(HOME.location().latitude());
        assertThat(event.deliveryLongitude()).isEqualTo(HOME.location().longitude());
        assertThat(event.placedAt()).isEqualTo(NOW);
        assertThat(event.promisedBy()).isEqualTo(NOW.plus(Duration.ofMinutes(14)));
        assertThat(event.history()).containsExactly(
                new OrderStatusChanged.Change(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY.value()),
                new OrderStatusChanged.Change(OrderStatus.PICKING, NOW.plusSeconds(90), StatusChangeSource.STORE,
                        STAFF.value()));
    }

    @Test
    void orderStatusChangedWhenJustPlacedShouldHaveNoPreviousStatus() {
        when(orders.findAccountId(ORDER.value())).thenReturn(Optional.of(BINAY.value()));

        publisher.orderStatusChanged(new OrderDetails(ORDER, STORE, OrderStatus.PAYMENT_PENDING, List.of(),
                rupees("56"), PaymentMethod.ONLINE, HOME, NOW, null,
                List.of(new OrderStatusChange(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER, BINAY)),
                null));

        assertThat(published().previousStatus()).isNull();
        assertThat(published().promisedBy()).isNull();
    }

    @Test
    void orderStatusChangedWhenStaffMovesOrderShouldWriteToAuditLog() {
        when(orders.findAccountId(ORDER.value())).thenReturn(Optional.of(BINAY.value()));

        publisher.orderStatusChanged(order(OrderStatus.PICKING,
                new OrderStatusChange(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY),
                new OrderStatusChange(OrderStatus.PICKING, NOW.plusSeconds(90), StatusChangeSource.STORE, STAFF)));

        AuditRecorded record = audited();
        assertThat(record.action()).isEqualTo("order.status-changed");
        assertThat(record.actor()).isEqualTo(AuditActor.account(STAFF.value()));
        assertThat(record.target()).isEqualTo(AuditTarget.of("order", ORDER.value()));
        assertThat(record.details()).isEqualTo(Map.of("from", "CONFIRMED", "to", "PICKING", "source", "STORE"));
        assertThat(record.occurredAt()).isEqualTo(NOW.plusSeconds(90));
    }

    @Test
    void orderStatusChangedWhenPlacedOrMovedByPaymentShouldNotWriteToAuditLog() {
        when(orders.findAccountId(ORDER.value())).thenReturn(Optional.of(BINAY.value()));
        OrderStatusChange placed = new OrderStatusChange(OrderStatus.PAYMENT_PENDING, NOW,
                StatusChangeSource.CUSTOMER, BINAY);

        publisher.orderStatusChanged(order(OrderStatus.PAYMENT_PENDING, placed));
        publisher.orderStatusChanged(order(OrderStatus.CONFIRMED, placed,
                new OrderStatusChange(OrderStatus.CONFIRMED, NOW.plusSeconds(30), StatusChangeSource.PAYMENT, null)));

        verify(events, never()).publish(any(AuditRecorded.class));
    }

    @Test
    void orderStatusChangedWhenOrderCannotBeFoundShouldThrowException() {
        when(orders.findAccountId(ORDER.value())).thenReturn(Optional.empty());
        OrderDetails order = new OrderDetails(ORDER, STORE, OrderStatus.CONFIRMED, List.of(), rupees("56"),
                PaymentMethod.CASH_ON_DELIVERY, HOME, NOW, null,
                List.of(new OrderStatusChange(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY)), null);

        assertThatThrownBy(() -> publisher.orderStatusChanged(order)).isInstanceOf(IllegalStateException.class);
        verify(events, never()).publish(any());
    }

    private static OrderDetails order(OrderStatus status, OrderStatusChange... history) {
        return new OrderDetails(ORDER, STORE, status, List.of(), rupees("56"), PaymentMethod.ONLINE, HOME, NOW, null,
                List.of(history), null);
    }

    private AuditRecorded audited() {
        ArgumentCaptor<AuditRecorded> record = ArgumentCaptor.forClass(AuditRecorded.class);
        verify(events).publish(record.capture());
        return record.getValue();
    }

    private OrderStatusChanged published() {
        ArgumentCaptor<OrderStatusChanged> event = ArgumentCaptor.forClass(OrderStatusChanged.class);
        verify(events).publish(event.capture());
        return event.getValue();
    }
}
