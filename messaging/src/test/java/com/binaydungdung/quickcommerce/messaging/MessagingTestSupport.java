package com.binaydungdung.quickcommerce.messaging;

import com.binaydungdung.quickcommerce.messaging.testing.TestKafka;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.util.Map;
import java.util.UUID;

/** Shared setup for the messaging tests that use the database and Kafka. */
public final class MessagingTestSupport {

    private MessagingTestSupport() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "messaging");
        TestKafka.register(registry);
    }

    /** A topic no other test uses. */
    public static String newTopic() {
        return "test." + UUID.randomUUID();
    }

    /** A template whose broker address goes nowhere and that gives up within half a second, like Kafka being down. */
    public static KafkaTemplate<String, String> kafkaThatIsDown() {
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:9",
                ProducerConfig.MAX_BLOCK_MS_CONFIG, 500,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 500,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 1000,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class)));
    }
}
