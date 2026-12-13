package com.binaydungdung.quickcommerce.messaging.api;

import java.util.UUID;

/**
 * Lets a consumer act on each event once, although Kafka can hand it the same event more than once: after a restart,
 * a rebalance, or when the relay sent it twice.
 */
public interface ProcessedEvents {

    /**
     * Records that the consumer handled the event and returns true, or returns false if it already had. Must run in
     * the transaction of the consumer's own change, so the record and the change are saved together or not at all.
     */
    boolean markProcessed(String consumer, UUID eventId);
}
