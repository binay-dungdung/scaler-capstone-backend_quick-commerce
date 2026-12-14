package com.binaydungdung.quickcommerce.delivery.events;

import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The consumer group rider-locations: keeps each rider's last point from the stream, for customers to follow their
 * order. The write only goes ahead when the point is newer than the one kept, so a point read twice or late changes
 * nothing, and the group needs no record of handled events. A failing message is tried a few times right away and
 * then dropped, with no retry topics: a newer point arrives within seconds and replaces it anyway.
 */
@Component
@ConditionalOnTrackingEnabled
public class RiderLocationConsumer {

    public static final String NAME = "rider-locations";

    private final EventReader reader;
    private final RiderLocationService locationService;

    public RiderLocationConsumer(EventReader reader, RiderLocationService locationService) {
        this.reader = reader;
        this.locationService = locationService;
    }

    @KafkaListener(id = NAME, groupId = NAME, topics = RiderLocationRecorded.TOPIC)
    public void onLocation(ConsumerRecord<String, String> record) {
        reader.read(record, RiderLocationRecorded.class).ifPresent(event -> locationService.keepLocation(
                new AccountId(event.riderId()), new GeoPoint(event.latitude(), event.longitude()),
                event.occurredAt()));
    }
}
