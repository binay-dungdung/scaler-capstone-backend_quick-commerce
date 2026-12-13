package com.binaydungdung.quickcommerce.ordering.events;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.api.ProcessedEvents;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.services.OrderEmails;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newProductId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The messages are written the way the relay writes them: the event's JSON with its type in a header. The
 * transaction manager is a mock, so a test can see that a failed email rolls the record of the event back too.
 */
class OrderEmailConsumerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));

    private final ObjectMapper json = new ObjectMapper().registerModule(new Jdk8Module())
            .registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final ProcessedEvents processedEvents = mock(ProcessedEvents.class);
    private final OrderEmails emails = mock(OrderEmails.class);
    private final DeadLetterService deadLetters = mock(DeadLetterService.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final OrderEmailConsumer consumer = new OrderEmailConsumer(new EventReader(json), processedEvents,
            emails, deadLetters, transactionManager);

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
    }

    @Test
    void onOrderEventShouldEmailOnceThoughKafkaHandsItOverTwice() throws Exception {
        OrderStatusChanged event = confirmed();
        when(processedEvents.markProcessed("order-emails", event.eventId())).thenReturn(true, false);

        consumer.onOrderEvent(record(OrderStatusChanged.TOPIC, "OrderStatusChanged", json.writeValueAsString(event)));
        consumer.onOrderEvent(record(OrderStatusChanged.TOPIC, "OrderStatusChanged", json.writeValueAsString(event)));

        verify(emails, times(1)).orderStatusChanged(event);
        verify(transactionManager, times(2)).commit(any());
    }

    @Test
    void onOrderEventWhenTypeIsAnotherShouldDoNothing() {
        consumer.onOrderEvent(record(OrderStatusChanged.TOPIC, "OrderItemsChanged", "{}"));

        verify(processedEvents, never()).markProcessed(any(), any());
        verify(emails, never()).orderStatusChanged(any());
    }

    @Test
    void onOrderEventWhenEmailFailsShouldThrowAndRollBackSoItIsTriedAgain() throws Exception {
        OrderStatusChanged event = confirmed();
        when(processedEvents.markProcessed("order-emails", event.eventId())).thenReturn(true);
        doThrow(new IllegalStateException("database down")).when(emails).orderStatusChanged(event);

        assertThatThrownBy(() -> consumer.onOrderEvent(record(OrderStatusChanged.TOPIC, "OrderStatusChanged",
                json.writeValueAsString(event)))).isInstanceOf(IllegalStateException.class);

        verify(transactionManager).rollback(any());
        verify(transactionManager, never()).commit(any());
    }

    @Test
    void onRefundEventShouldEmailOnce() throws Exception {
        RefundCompleted event = new RefundCompleted(UUID.randomUUID(), NOW, UUID.randomUUID(), Optional.empty(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("101.00"), "INR", 1,
                GatewayName.RAZORPAY);
        when(processedEvents.markProcessed("order-emails", event.eventId())).thenReturn(true);

        consumer.onRefundEvent(record(RefundCompleted.TOPIC, "RefundCompleted", json.writeValueAsString(event)));

        verify(emails).refundCompleted(event);
    }

    @Test
    void onDeadLetterShouldKeepMessageForAdmins() {
        ConsumerRecord<String, String> record = record("ordering.order-events-order-emails-dlt", "OrderStatusChanged",
                "{}");

        consumer.onDeadLetter(record);

        verify(deadLetters).record("order-emails", record);
    }

    private static OrderStatusChanged confirmed() {
        OrderId order = new OrderId(UUID.randomUUID());
        return OrderStatusChanged.of(new OrderDetails(order, new StoreId(UUID.randomUUID()), OrderStatus.CONFIRMED,
                List.of(new OrderItemDetails(newProductId(), "Toned Milk", "500 ml", 2, rupees("28"), rupees("56"))),
                rupees("56"), PaymentMethod.CASH_ON_DELIVERY, HOME, NOW, NOW.plus(Duration.ofMinutes(14)),
                List.of(new OrderStatusChange(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY)),
                null), BINAY.value());
    }

    private static ConsumerRecord<String, String> record(String topic, String eventType, String value) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(topic, 0, 0, "key", value);
        record.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE, eventType.getBytes(StandardCharsets.UTF_8)));
        return record;
    }
}
