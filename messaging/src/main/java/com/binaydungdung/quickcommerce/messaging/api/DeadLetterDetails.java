package com.binaydungdung.quickcommerce.messaging.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A message that a consumer gave up on after its retries. topic, partition and offset say where it was first read.
 * eventId and eventType are null for a message that did not carry them. replayedAt and replayedBy are set once a
 * platform admin sent it again.
 */
public record DeadLetterDetails(
        UUID id,
        String consumer,
        String topic,
        int partition,
        long offset,
        String key,
        UUID eventId,
        String eventType,
        String payload,
        String error,
        Instant failedAt,
        Instant replayedAt,
        UUID replayedBy
) {
}
