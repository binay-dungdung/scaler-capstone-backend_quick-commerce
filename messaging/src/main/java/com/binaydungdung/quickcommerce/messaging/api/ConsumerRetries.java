package com.binaydungdung.quickcommerce.messaging.api;

/**
 * Placeholders for a consumer's {@code @RetryableTopic}, so every consumer retries the same way and the values come
 * from messaging.retry and messaging.topics. Durations are written the ISO way (PT2S) and turned into milliseconds here.
 * Each consumer still names its own retry and dead-letter suffix, because two consumer groups reading one topic
 * must not share retry topics: each would also read the other's failed messages.
 */
public final class ConsumerRetries {

    public static final String ATTEMPTS = "${messaging.retry.attempts:4}";
    public static final String FIRST_DELAY =
            "#{T(java.time.Duration).parse('${messaging.retry.first-delay:PT2S}').toMillis()}";
    public static final String MULTIPLIER = "${messaging.retry.multiplier:5.0}";
    public static final String MAX_DELAY =
            "#{T(java.time.Duration).parse('${messaging.retry.max-delay:PT1M}').toMillis()}";
    public static final String PARTITIONS = "${messaging.topics.partitions:3}";
    public static final String REPLICAS = "${messaging.topics.replicas:1}";
    public static final String KAFKA_TEMPLATE = "kafkaTemplate";

    private ConsumerRetries() {
    }
}
