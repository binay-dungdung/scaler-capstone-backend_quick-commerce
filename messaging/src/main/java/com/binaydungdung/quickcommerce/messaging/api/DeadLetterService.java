package com.binaydungdung.quickcommerce.messaging.api;

import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.util.Optional;
import java.util.UUID;

/**
 * Keeps the messages consumers gave up on, so they are not lost when the dead-letter topic's retention runs out, and
 * lets a platform admin send one again once the cause is fixed.
 */
public interface DeadLetterService {

    /**
     * Called by a consumer's dead-letter handler with the message from its dead-letter topic. Where it was first read
     * and why it failed come from the headers Spring added. The same message recorded twice is kept once.
     */
    void record(String consumer, ConsumerRecord<String, String> record);

    /** The ones not sent again yet, newest first. */
    DeadLetterPage listWaiting(int page, int size);

    Optional<DeadLetterDetails> find(UUID deadLetterId);

    /**
     * Sends the message again to the topic it was first read from, with its key, value and event headers, and waits
     * for Kafka to take it. Every consumer group of that topic reads it again; those that already handled the event
     * skip it.
     */
    Result<DeadLetterDetails, ReplayFailure> replay(UUID deadLetterId, UUID replayedBy);
}
