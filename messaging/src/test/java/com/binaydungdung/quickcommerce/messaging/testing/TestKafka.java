package com.binaydungdung.quickcommerce.messaging.testing;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.kafka.KafkaContainer;

/**
 * One single-broker Kafka container for every test of a module that needs Kafka. It starts once per test run and
 * Testcontainers stops it when the JVM exits. The native image starts in about a second. The broker creates topics
 * on first use, so a test does not have to create the ones it reads.
 */
public final class TestKafka {

    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:3.9.1");

    static {
        KAFKA.start();
    }

    private TestKafka() {
    }

    public static String bootstrapServers() {
        return KAFKA.getBootstrapServers();
    }

    /** Points the app at the container. */
    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
