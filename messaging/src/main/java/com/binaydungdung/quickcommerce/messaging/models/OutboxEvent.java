package com.binaydungdung.quickcommerce.messaging.models;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An event waiting to be sent to Kafka. It is stored in the same transaction as the change it is about, so it is sent
 * if and only if that change is committed. The id is the event's id. position is given by the database when the row
 * is inserted and is only read by the relay's queries. The row stays after it is sent, with publishedAt set, until the
 * cleanup deletes it, so a sent event can still be looked up for a while. failedAt is set when Kafka refused the event
 * for good, such as for being too large. traceParent is the W3C traceparent of the request or job that wrote the
 * event, so the relay can send it in that trace; it is null when tracing is off.
 */
@Entity
@Table(schema = "messaging", name = "outbox_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent extends NewEntityTracking {

    public static final int MAX_TOPIC_LENGTH = 200;
    public static final int MAX_KEY_LENGTH = 200;
    public static final int MAX_TYPE_LENGTH = 100;
    public static final int MAX_ERROR_LENGTH = 500;
    public static final int TRACE_PARENT_LENGTH = 55;

    @Id
    private UUID id;

    @Column(insertable = false, updatable = false)
    private Long position;

    @Column(nullable = false, updatable = false, length = MAX_TOPIC_LENGTH)
    private String topic;

    @Column(name = "message_key", nullable = false, updatable = false, length = MAX_KEY_LENGTH)
    private String messageKey;

    @Column(name = "event_type", nullable = false, updatable = false, length = MAX_TYPE_LENGTH)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;

    @Column(name = "causation_id", updatable = false)
    private UUID causationId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "failed_at")
    private Instant failedAt;

    @Column(name = "trace_parent", updatable = false, length = TRACE_PARENT_LENGTH)
    private String traceParent;

    /** traceParent may be null; one of any other length than a W3C traceparent is dropped rather than stored. */
    public static OutboxEvent of(DomainEvent event, String payload, String traceParent, Instant now) {
        Objects.requireNonNull(event, "event must not be null");
        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.id = Objects.requireNonNull(event.eventId(), "eventId must not be null");
        outboxEvent.topic = requireLength(event.topic(), MAX_TOPIC_LENGTH, "topic");
        outboxEvent.messageKey = requireLength(event.key(), MAX_KEY_LENGTH, "key");
        outboxEvent.eventType = requireLength(event.getClass().getSimpleName(), MAX_TYPE_LENGTH, "event type");
        outboxEvent.payload = Objects.requireNonNull(payload, "payload must not be null");
        outboxEvent.correlationId = Objects.requireNonNull(event.correlationId(), "correlationId must not be null");
        outboxEvent.causationId = event.causationId().orElse(null);
        outboxEvent.occurredAt = Objects.requireNonNull(event.occurredAt(), "occurredAt must not be null");
        outboxEvent.createdAt = now;
        outboxEvent.traceParent =
                traceParent != null && traceParent.length() == TRACE_PARENT_LENGTH ? traceParent : null;
        return outboxEvent;
    }

    private static String requireLength(String value, int max, String name) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new IllegalArgumentException(name + " must have 1 to " + max + " characters, was " + value);
        }
        return value;
    }
}
