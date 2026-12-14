package com.binaydungdung.quickcommerce.delivery.events;

import com.binaydungdung.quickcommerce.delivery.TestDelivery;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** The messages are written the way the publisher writes them: the event's JSON with its type in a header. */
class RiderLocationConsumerTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new Jdk8Module())
            .registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final RiderLocationService locationService = mock(RiderLocationService.class);
    private final RiderLocationConsumer consumer = new RiderLocationConsumer(new EventReader(json), locationService);

    private final UUID binay = UUID.randomUUID();

    @Test
    void onLocationShouldKeepPointWithTimeItWasTaken() throws Exception {
        RiderLocationRecorded event = RiderLocationRecorded.of(binay, UUID.randomUUID(), null, 12.93, 77.62,
                TestDelivery.NOW);

        consumer.onLocation(record(json.writeValueAsString(event), "RiderLocationRecorded"));

        verify(locationService).keepLocation(new AccountId(binay), new GeoPoint(12.93, 77.62), TestDelivery.NOW);
    }

    @Test
    void onLocationWhenOtherEventTypeShouldDoNothing() {
        consumer.onLocation(record("{}", "SomethingElse"));

        verify(locationService, never()).keepLocation(any(), any(), any());
    }

    private ConsumerRecord<String, String> record(String value, String type) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(RiderLocationRecorded.TOPIC, 0, 0,
                binay.toString(), value);
        record.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE, type.getBytes(StandardCharsets.UTF_8)));
        return record;
    }
}
