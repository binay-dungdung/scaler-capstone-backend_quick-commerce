package com.binaydungdung.quickcommerce.audit.events;

import com.binaydungdung.quickcommerce.audit.api.AuditService;
import com.binaydungdung.quickcommerce.messaging.api.ConsumerRetries;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.api.UnreadableEventException;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

/**
 * The consumer group audit-log: reads the records every module publishes and stores them. The table's key is the
 * record's own id and time, so a record Kafka hands over twice is stored once without a processed-events row. A
 * record that fails, such as while the database is down, is tried again from this group's retry topics and then kept
 * as a dead letter for a platform admin, so no record is lost without a trace.
 */
@Component
public class AuditRecordConsumer {

    public static final String NAME = "audit-log";

    private final EventReader reader;
    private final AuditService auditService;
    private final DeadLetterService deadLetters;

    public AuditRecordConsumer(EventReader reader, AuditService auditService, DeadLetterService deadLetters) {
        this.reader = reader;
        this.auditService = auditService;
        this.deadLetters = deadLetters;
    }

    @RetryableTopic(attempts = ConsumerRetries.ATTEMPTS,
            backoff = @Backoff(delayExpression = ConsumerRetries.FIRST_DELAY,
                    multiplierExpression = ConsumerRetries.MULTIPLIER,
                    maxDelayExpression = ConsumerRetries.MAX_DELAY),
            numPartitions = ConsumerRetries.PARTITIONS, replicationFactor = ConsumerRetries.REPLICAS,
            retryTopicSuffix = "-" + NAME + "-retry", dltTopicSuffix = "-" + NAME + "-dlt",
            exclude = UnreadableEventException.class, kafkaTemplate = ConsumerRetries.KAFKA_TEMPLATE)
    @KafkaListener(id = NAME, groupId = NAME, topics = AuditRecorded.TOPIC)
    public void onAuditRecord(ConsumerRecord<String, String> record) {
        reader.read(record, AuditRecorded.class).ifPresent(auditService::store);
    }

    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        deadLetters.record(NAME, record);
    }
}
