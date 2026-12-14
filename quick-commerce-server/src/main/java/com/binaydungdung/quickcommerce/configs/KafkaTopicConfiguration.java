package com.binaydungdung.quickcommerce.configs;

import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.identity.api.registration.AccountRegistered;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.messaging.configs.MessagingProperties;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import java.time.Duration;

/**
 * Every topic the app publishes to, in one place, created at startup if missing; an existing topic is left as it is,
 * except that more partitions are added when asked for. Event topics keep messages for 7 days, shorter than consumers
 * remember handled events. The rider location stream keeps them for a day: a point is useless after minutes, and the
 * day is for looking into problems. Consumers' retry and dead-letter topics are created by Spring Kafka itself.
 */
@Configuration
public class KafkaTopicConfiguration {

    static final Duration EVENT_RETENTION = Duration.ofDays(7);
    static final Duration LOCATION_RETENTION = Duration.ofDays(1);

    @Bean
    KafkaAdmin.NewTopics appTopics(MessagingProperties properties) {
        MessagingProperties.Topics topics = properties.topics();
        return new KafkaAdmin.NewTopics(
                topic(AccountRegistered.TOPIC, topics, EVENT_RETENTION),
                topic(OrderStatusChanged.TOPIC, topics, EVENT_RETENTION),
                topic(RefundCompleted.TOPIC, topics, EVENT_RETENTION),
                topic(DeliveryStatusChanged.TOPIC, topics, EVENT_RETENTION),
                topic(ProductChanged.TOPIC, topics, EVENT_RETENTION),
                topic(InStockChanged.TOPIC, topics, EVENT_RETENTION),
                topic(AuditRecorded.TOPIC, topics, EVENT_RETENTION),
                topic(RiderLocationRecorded.TOPIC, topics, LOCATION_RETENTION));
    }

    private static NewTopic topic(String name, MessagingProperties.Topics topics, Duration retention) {
        return TopicBuilder.name(name)
                .partitions(topics.partitions())
                .replicas(topics.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(retention.toMillis()))
                .build();
    }
}
