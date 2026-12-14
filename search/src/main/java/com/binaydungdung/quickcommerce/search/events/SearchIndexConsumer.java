package com.binaydungdung.quickcommerce.search.events;

import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.messaging.api.ConsumerRetries;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.api.UnreadableEventException;
import com.binaydungdung.quickcommerce.search.configs.ConditionalOnSearchEnabled;
import com.binaydungdung.quickcommerce.search.services.ProductIndex;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * The consumer group search-index: keeps the search index up to date with product and stock events. It runs only
 * while the index is turned on. Writes carry versions and the index skips one that is not newer, so an event handed
 * over twice, or after a newer one, changes nothing, and no processed-events record is needed. While Elasticsearch is
 * down, a message is tried again from this group's retry topics and then kept in its dead-letter topic; a platform
 * admin replays those or rebuilds the index once it is back.
 */
@Component
@ConditionalOnSearchEnabled
@ConditionalOnProperty(name = "search.index.enabled", havingValue = "true")
public class SearchIndexConsumer {

    public static final String NAME = "search-index";

    private final EventReader reader;
    private final ProductIndex index;
    private final DeadLetterService deadLetters;

    public SearchIndexConsumer(EventReader reader, ProductIndex index, DeadLetterService deadLetters) {
        this.reader = reader;
        this.index = index;
        this.deadLetters = deadLetters;
    }

    @RetryableTopic(attempts = ConsumerRetries.ATTEMPTS,
            backoff = @Backoff(delayExpression = ConsumerRetries.FIRST_DELAY,
                    multiplierExpression = ConsumerRetries.MULTIPLIER,
                    maxDelayExpression = ConsumerRetries.MAX_DELAY),
            numPartitions = ConsumerRetries.PARTITIONS, replicationFactor = ConsumerRetries.REPLICAS,
            retryTopicSuffix = "-" + NAME + "-retry", dltTopicSuffix = "-" + NAME + "-dlt",
            exclude = UnreadableEventException.class, kafkaTemplate = ConsumerRetries.KAFKA_TEMPLATE)
    @KafkaListener(id = NAME + "-products", groupId = NAME, topics = ProductChanged.TOPIC)
    public void onProductEvent(ConsumerRecord<String, String> record) throws IOException {
        Optional<ProductChanged> event = reader.read(record, ProductChanged.class);
        if (event.isPresent()) {
            index.createIfMissing();
            index.write(event.get());
        }
    }

    @RetryableTopic(attempts = ConsumerRetries.ATTEMPTS,
            backoff = @Backoff(delayExpression = ConsumerRetries.FIRST_DELAY,
                    multiplierExpression = ConsumerRetries.MULTIPLIER,
                    maxDelayExpression = ConsumerRetries.MAX_DELAY),
            numPartitions = ConsumerRetries.PARTITIONS, replicationFactor = ConsumerRetries.REPLICAS,
            retryTopicSuffix = "-" + NAME + "-retry", dltTopicSuffix = "-" + NAME + "-dlt",
            exclude = UnreadableEventException.class, kafkaTemplate = ConsumerRetries.KAFKA_TEMPLATE)
    @KafkaListener(id = NAME + "-stock", groupId = NAME, topics = InStockChanged.TOPIC)
    public void onStockEvent(ConsumerRecord<String, String> record) throws IOException {
        Optional<InStockChanged> event = reader.read(record, InStockChanged.class);
        if (event.isPresent()) {
            index.createIfMissing();
            index.write(event.get());
        }
    }

    /** Both listeners' dead-letter topics come here; the message's headers say which topic it was read from. */
    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        deadLetters.record(NAME, record);
    }
}
