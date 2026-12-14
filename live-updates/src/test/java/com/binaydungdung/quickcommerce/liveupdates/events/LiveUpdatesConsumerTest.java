package com.binaydungdung.quickcommerce.liveupdates.events;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.api.UnreadableEventException;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.OTHER_RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.STORE;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class LiveUpdatesConsumerTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new Jdk8Module())
            .registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final LiveStreams streams = mock(LiveStreams.class);
    private final LiveUpdatesConsumer consumer = new LiveUpdatesConsumer(new EventReader(json), streams);

    @Test
    void onEventWhenOrderChangesShouldReachOrderAndStore() throws Exception {
        OrderStatusChanged event = TestLiveUpdates.orderChanged(CONFIRMED);

        consumer.onEvent(record(OrderStatusChanged.TOPIC, "OrderStatusChanged", json.writeValueAsString(event)));

        verify(streams).publish(eq(LiveStreams.orderKey(ORDER)), any(OrderStatusChanged.class));
        verify(streams).publish(eq(LiveStreams.storeKey(STORE)), any(OrderStatusChanged.class));
        verifyNoMoreInteractions(streams);
    }

    @Test
    void onEventWhenDeliveryIsGivenBackShouldReachBothRiders() throws Exception {
        DeliveryStatusChanged event = TestLiveUpdates.deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, OTHER_RIDER, 3);

        consumer.onEvent(record(DeliveryStatusChanged.TOPIC, "DeliveryStatusChanged", json.writeValueAsString(event)));

        verify(streams).publish(LiveStreams.orderKey(ORDER), event);
        verify(streams).publish(LiveStreams.storeKey(STORE), event);
        verify(streams).publish(LiveStreams.riderKey(RIDER), event);
        verify(streams).publish(LiveStreams.riderKey(OTHER_RIDER), event);
        verifyNoMoreInteractions(streams);
    }

    @Test
    void onEventWhenRiderHasNoOrderShouldReachNoStream() throws Exception {
        RiderLocationRecorded carrying = TestLiveUpdates.location(RIDER, 12.95, 77.63, TestLiveUpdates.NOW);
        RiderLocationRecorded between = RiderLocationRecorded.of(RIDER, STORE, null, 12.95, 77.63,
                TestLiveUpdates.NOW);

        consumer.onEvent(record(RiderLocationRecorded.TOPIC, "RiderLocationRecorded",
                json.writeValueAsString(between)));
        verify(streams, never()).publish(any(), any());
        consumer.onEvent(record(RiderLocationRecorded.TOPIC, "RiderLocationRecorded",
                json.writeValueAsString(carrying)));

        verify(streams).publish(LiveStreams.orderKey(ORDER), carrying);
        verifyNoMoreInteractions(streams);
    }

    @Test
    void onEventWhenTypeIsUnknownShouldDoNothingAndWhenUnreadableShouldThrow() {
        consumer.onEvent(record(OrderStatusChanged.TOPIC, "OrderItemsChanged", "{}"));
        verify(streams, never()).publish(any(), any());

        assertThatThrownBy(() -> consumer.onEvent(record(OrderStatusChanged.TOPIC, "OrderStatusChanged", "{")))
                .isInstanceOf(UnreadableEventException.class);
    }

    private static ConsumerRecord<String, String> record(String topic, String type, String value) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(topic, 0, 0, ORDER.toString(), value);
        record.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE, type.getBytes(StandardCharsets.UTF_8)));
        return record;
    }
}
