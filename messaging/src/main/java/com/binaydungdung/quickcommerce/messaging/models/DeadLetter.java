package com.binaydungdung.quickcommerce.messaging.models;

import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** A message a consumer gave up on, kept until a platform admin sends it again. Inserted only by a native query. */
@Entity
@Table(schema = "messaging", name = "dead_letters")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeadLetter extends NewEntityTracking {

    public static final int MAX_ERROR_LENGTH = 1000;

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String consumer;

    @Column(nullable = false, updatable = false)
    private String topic;

    @Column(name = "topic_partition", nullable = false, updatable = false)
    private int partition;

    @Column(name = "topic_offset", nullable = false, updatable = false)
    private long offset;

    @Column(name = "message_key", updatable = false)
    private String messageKey;

    @Column(name = "event_id", updatable = false)
    private UUID eventId;

    @Column(name = "event_type", updatable = false)
    private String eventType;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String payload;

    @Column(nullable = false, updatable = false, length = MAX_ERROR_LENGTH)
    private String error;

    @Column(name = "failed_at", nullable = false, updatable = false)
    private Instant failedAt;

    @Column(name = "replayed_at")
    private Instant replayedAt;

    @Column(name = "replayed_by")
    private UUID replayedBy;

    public boolean isReplayed() {
        return replayedAt != null;
    }
}
