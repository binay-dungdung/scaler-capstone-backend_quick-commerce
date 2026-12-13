package com.binaydungdung.quickcommerce.messaging.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * outbox: every interval, the instance holding the relay lease sends up to batchSize waiting events to Kafka and
 * repeats while it finds full batches. It waits up to sendTimeout for Kafka to take a batch. The lease lasts leaseFor
 * and is renewed before each batch, so if that instance stops, another takes over once leaseFor has passed. When Kafka
 * does not take an event, the relay stops for pauseAfterFailure. Every backlogCheckInterval each instance reads how
 * many events are waiting, for the metrics. Every cleanup interval, events sent longer than keepFor ago are deleted,
 * batchSize rows per transaction.
 * <p>
 * processedEvents.keepFor: how long a consumer remembers the events it handled. It must be longer than Kafka keeps
 * messages, or an old message read again would be handled twice. directSendTimeout: how long a direct publish waits.
 * topics: partitions and replicas of the topics the app creates; replicas must be at most the number of brokers.
 * retry: a consumer tries a message attempts times in all, the first right away and the others from retry topics,
 * waiting firstDelay, then multiplier times longer each time up to maxDelay, before the dead-letter topic.
 */
@ConfigurationProperties("messaging")
public record MessagingProperties(
        Outbox outbox,
        ProcessedEvents processedEvents,
        Duration directSendTimeout,
        Topics topics,
        Retry retry
) {

    public MessagingProperties {
        outbox = outbox == null ? new Outbox(null, null, null, null, null, null, null) : outbox;
        processedEvents = processedEvents == null ? new ProcessedEvents(null) : processedEvents;
        directSendTimeout = directSendTimeout == null ? Duration.ofSeconds(2) : directSendTimeout;
        topics = topics == null ? new Topics(null, null) : topics;
        retry = retry == null ? new Retry(null, null, null, null) : retry;
        requirePositive(directSendTimeout, "direct-send-timeout");
    }

    public record Outbox(
            Duration interval,
            Integer batchSize,
            Duration sendTimeout,
            Duration leaseFor,
            Duration pauseAfterFailure,
            Duration backlogCheckInterval,
            Cleanup cleanup
    ) {

        public Outbox {
            interval = interval == null ? Duration.ofMillis(500) : interval;
            batchSize = batchSize == null ? 100 : batchSize;
            sendTimeout = sendTimeout == null ? Duration.ofSeconds(10) : sendTimeout;
            leaseFor = leaseFor == null ? Duration.ofSeconds(30) : leaseFor;
            pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(5) : pauseAfterFailure;
            backlogCheckInterval = backlogCheckInterval == null ? Duration.ofSeconds(30) : backlogCheckInterval;
            cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
            requirePositive(interval, "outbox.interval");
            requirePositive(sendTimeout, "outbox.send-timeout");
            requirePositive(pauseAfterFailure, "outbox.pause-after-failure");
            requirePositive(backlogCheckInterval, "outbox.backlog-check-interval");
            if (batchSize < 1) {
                throw new IllegalArgumentException("messaging.outbox.batch-size must be at least 1");
            }
            if (leaseFor.compareTo(sendTimeout.multipliedBy(2)) < 0) {
                throw new IllegalArgumentException(
                        "messaging.outbox.lease-for must be at least twice send-timeout, so a lease does not run out "
                                + "while a batch is being sent");
            }
        }
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(3) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            requirePositive(interval, "outbox.cleanup.interval");
            if (keepFor.isNegative()) {
                throw new IllegalArgumentException("messaging.outbox.cleanup.keep-for must not be negative");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("messaging.outbox.cleanup.batch-size must be at least 1");
            }
        }
    }

    public record ProcessedEvents(Duration keepFor) {

        public ProcessedEvents {
            keepFor = keepFor == null ? Duration.ofDays(14) : keepFor;
            requirePositive(keepFor, "processed-events.keep-for");
        }
    }

    public record Topics(Integer partitions, Integer replicas) {

        public Topics {
            partitions = partitions == null ? 3 : partitions;
            replicas = replicas == null ? 1 : replicas;
            if (partitions < 1) {
                throw new IllegalArgumentException("messaging.topics.partitions must be at least 1");
            }
            if (replicas < 1) {
                throw new IllegalArgumentException("messaging.topics.replicas must be at least 1");
            }
        }
    }

    /** Read by the consumers' retry annotations through placeholders; checked here so a bad value stops the app. */
    public record Retry(Integer attempts, Duration firstDelay, Double multiplier, Duration maxDelay) {

        public Retry {
            attempts = attempts == null ? 4 : attempts;
            firstDelay = firstDelay == null ? Duration.ofSeconds(2) : firstDelay;
            multiplier = multiplier == null ? 5.0 : multiplier;
            maxDelay = maxDelay == null ? Duration.ofMinutes(1) : maxDelay;
            if (attempts < 1) {
                throw new IllegalArgumentException("messaging.retry.attempts must be at least 1");
            }
            requirePositive(firstDelay, "retry.first-delay");
            if (multiplier < 1) {
                throw new IllegalArgumentException("messaging.retry.multiplier must be at least 1");
            }
            if (maxDelay.compareTo(firstDelay) < 0) {
                throw new IllegalArgumentException("messaging.retry.max-delay must not be shorter than first-delay");
            }
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("messaging." + name + " must be positive");
        }
    }
}
