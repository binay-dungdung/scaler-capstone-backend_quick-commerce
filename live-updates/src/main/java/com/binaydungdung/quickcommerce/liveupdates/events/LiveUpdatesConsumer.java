package com.binaydungdung.quickcommerce.liveupdates.events;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.liveupdates.configs.LiveUpdatesConfiguration;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;

/**
 * Reads order, delivery and rider location events and hands each to the streams on this server that show it. The
 * consumer group is this server's alone, named live-updates- and a random id, so every server gets every event; it
 * starts at the end of each partition, since a stream starts from a snapshot and needs only what happens after, and it
 * never commits offsets, so the group is gone once the server stops. A message that cannot be read is logged and
 * skipped: the next event about the same order or rider replaces it.
 */
public class LiveUpdatesConsumer {

    public static final String ID = "live-updates";

    private final EventReader reader;
    private final LiveStreams streams;

    public LiveUpdatesConsumer(EventReader reader, LiveStreams streams) {
        this.reader = reader;
        this.streams = streams;
    }

    @KafkaListener(id = ID, idIsGroup = false, groupId = "live-updates-${random.uuid}",
            containerFactory = LiveUpdatesConfiguration.LISTENER_FACTORY,
            topics = {OrderStatusChanged.TOPIC, DeliveryStatusChanged.TOPIC, RiderLocationRecorded.TOPIC},
            properties = "auto.offset.reset=latest")
    public void onEvent(ConsumerRecord<String, String> record) {
        switch (record.topic()) {
            case OrderStatusChanged.TOPIC -> reader.read(record, OrderStatusChanged.class).ifPresent(event -> {
                streams.publish(LiveStreams.orderKey(event.orderId()), event);
                streams.publish(LiveStreams.storeKey(event.storeId()), event);
            });
            case DeliveryStatusChanged.TOPIC -> reader.read(record, DeliveryStatusChanged.class).ifPresent(event -> {
                streams.publish(LiveStreams.orderKey(event.orderId()), event);
                streams.publish(LiveStreams.storeKey(event.storeId()), event);
                if (event.riderId() != null) {
                    streams.publish(LiveStreams.riderKey(event.riderId()), event);
                }
                if (event.previousRiderId() != null) {
                    streams.publish(LiveStreams.riderKey(event.previousRiderId()), event);
                }
            });
            case RiderLocationRecorded.TOPIC -> reader.read(record, RiderLocationRecorded.class).ifPresent(event -> {
                if (event.orderId() != null) {
                    streams.publish(LiveStreams.orderKey(event.orderId()), event);
                }
            });
            default -> {
                // Only the three topics above are read
            }
        }
    }
}
