package com.binaydungdung.quickcommerce.ordering.events;

import com.binaydungdung.quickcommerce.messaging.api.ConsumerRetries;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.api.ProcessedEvents;
import com.binaydungdung.quickcommerce.messaging.api.UnreadableEventException;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.services.OrderEmails;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * The consumer group order-emails: reads order and refund events and emails the customer through {@link OrderEmails}.
 * Each event is handled in one transaction that records it as handled and queues the email, so an event Kafka hands
 * over twice sends one email. A message that fails is tried again from this group's own retry topics, a few seconds
 * and then longer apart, while the partition goes on with the next messages; after the last try it goes to this
 * group's dead-letter topic and is kept for a platform admin. Retrying can put an email after one about a later
 * change of the same order; each email says which change it is about, so that is acceptable here.
 */
@Component
public class OrderEmailConsumer {

    public static final String NAME = "order-emails";

    private final EventReader reader;
    private final ProcessedEvents processedEvents;
    private final OrderEmails emails;
    private final DeadLetterService deadLetters;
    private final TransactionTemplate transaction;

    public OrderEmailConsumer(EventReader reader, ProcessedEvents processedEvents, OrderEmails emails,
                              DeadLetterService deadLetters, PlatformTransactionManager transactionManager) {
        this.reader = reader;
        this.processedEvents = processedEvents;
        this.emails = emails;
        this.deadLetters = deadLetters;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @RetryableTopic(attempts = ConsumerRetries.ATTEMPTS,
            backoff = @Backoff(delayExpression = ConsumerRetries.FIRST_DELAY,
                    multiplierExpression = ConsumerRetries.MULTIPLIER,
                    maxDelayExpression = ConsumerRetries.MAX_DELAY),
            numPartitions = ConsumerRetries.PARTITIONS, replicationFactor = ConsumerRetries.REPLICAS,
            retryTopicSuffix = "-" + NAME + "-retry", dltTopicSuffix = "-" + NAME + "-dlt",
            exclude = UnreadableEventException.class, kafkaTemplate = ConsumerRetries.KAFKA_TEMPLATE)
    @KafkaListener(id = NAME + "-orders", groupId = NAME, topics = OrderStatusChanged.TOPIC)
    public void onOrderEvent(ConsumerRecord<String, String> record) {
        reader.read(record, OrderStatusChanged.class).ifPresent(event -> handleOnce(event.eventId(),
                () -> emails.orderStatusChanged(event)));
    }

    @RetryableTopic(attempts = ConsumerRetries.ATTEMPTS,
            backoff = @Backoff(delayExpression = ConsumerRetries.FIRST_DELAY,
                    multiplierExpression = ConsumerRetries.MULTIPLIER,
                    maxDelayExpression = ConsumerRetries.MAX_DELAY),
            numPartitions = ConsumerRetries.PARTITIONS, replicationFactor = ConsumerRetries.REPLICAS,
            retryTopicSuffix = "-" + NAME + "-retry", dltTopicSuffix = "-" + NAME + "-dlt",
            exclude = UnreadableEventException.class, kafkaTemplate = ConsumerRetries.KAFKA_TEMPLATE)
    @KafkaListener(id = NAME + "-refunds", groupId = NAME, topics = RefundCompleted.TOPIC)
    public void onRefundEvent(ConsumerRecord<String, String> record) {
        reader.read(record, RefundCompleted.class).ifPresent(event -> handleOnce(event.eventId(),
                () -> emails.refundCompleted(event)));
    }

    /** Both listeners' dead-letter topics come here; the message's headers say which topic it was read from. */
    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        deadLetters.record(NAME, record);
    }

    private void handleOnce(UUID eventId, Runnable handler) {
        transaction.executeWithoutResult(status -> {
            if (processedEvents.markProcessed(NAME, eventId)) {
                handler.run();
            }
        });
    }
}
