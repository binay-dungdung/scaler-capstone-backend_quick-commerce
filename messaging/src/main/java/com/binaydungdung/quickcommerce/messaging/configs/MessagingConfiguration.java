package com.binaydungdung.quickcommerce.messaging.configs;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.DirectEventPublisher;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.api.ProcessedEvents;
import com.binaydungdung.quickcommerce.messaging.repositories.DeadLetterRepository;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.messaging.services.DefaultDeadLetterService;
import com.binaydungdung.quickcommerce.messaging.services.DefaultProcessedEvents;
import com.binaydungdung.quickcommerce.messaging.services.EventJson;
import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.messaging.services.KafkaDirectEventPublisher;
import com.binaydungdung.quickcommerce.messaging.services.OutboxBacklog;
import com.binaydungdung.quickcommerce.messaging.services.OutboxCleanup;
import com.binaydungdung.quickcommerce.messaging.services.OutboxEventPublisher;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.messaging.services.OutboxTracing;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Clock;

/**
 * Kafka itself (servers, producer and consumer settings) comes from spring.kafka, set up by Spring Boot. The producer
 * and consumers work with String keys and JSON String values, so no Java class names travel in messages.
 */
@Configuration
@EnableConfigurationProperties(MessagingProperties.class)
public class MessagingConfiguration {

    @Bean
    EventJson eventJson(ObjectMapper objectMapper) {
        return new EventJson(objectMapper);
    }

    @Bean
    EventReader eventReader(EventJson eventJson) {
        return new EventReader(eventJson.mapper());
    }

    /** The server gets its observation registry, with tracing, from actuator; without one, events carry no trace. */
    @Bean
    OutboxTracing outboxTracing(ObjectProvider<ObservationRegistry> observations) {
        return new OutboxTracing(observations.getIfAvailable(() -> ObservationRegistry.NOOP));
    }

    @Bean
    DomainEventPublisher domainEventPublisher(OutboxEventRepository outbox, EventJson eventJson,
                                              OutboxTracing outboxTracing, Clock clock) {
        return new OutboxEventPublisher(outbox, eventJson, outboxTracing, clock);
    }

    @Bean
    DirectEventPublisher directEventPublisher(KafkaTemplate<String, String> kafka, EventJson eventJson,
                                              MessagingProperties properties, MeterRegistry meters) {
        return new KafkaDirectEventPublisher(kafka, eventJson, properties.directSendTimeout(), meters);
    }

    @Bean
    ProcessedEvents processedEvents(JdbcTemplate jdbc, Clock clock) {
        return new DefaultProcessedEvents(jdbc, clock);
    }

    @Bean
    DeadLetterService deadLetterService(DeadLetterRepository deadLetters, KafkaTemplate<String, String> kafka,
                                        MessagingProperties properties, MeterRegistry meters, Clock clock) {
        return new DefaultDeadLetterService(deadLetters, kafka, properties.outbox().sendTimeout(), meters, clock);
    }

    @Bean
    JobLease jobLease(JdbcTemplate jdbc, Clock clock) {
        return new JobLease(jdbc, clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean(destroyMethod = "stop")
    OutboxRelay outboxRelay(OutboxEventRepository outbox, JobLease jobLease, KafkaTemplate<String, String> kafka,
                            OutboxTracing outboxTracing, MessagingProperties properties, MeterRegistry meters,
                            Clock clock) {
        return new OutboxRelay(outbox, jobLease, kafka, outboxTracing, properties.outbox(), meters, clock);
    }

    /** Checks on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    OutboxBacklog outboxBacklog(OutboxEventRepository outbox, MeterRegistry meters, Clock clock) {
        return new OutboxBacklog(outbox, meters, clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    OutboxCleanup outboxCleanup(OutboxEventRepository outbox, JdbcTemplate jdbc, MessagingProperties properties,
                                Clock clock) {
        return new OutboxCleanup(outbox, jdbc, properties.outbox().cleanup().keepFor(),
                properties.processedEvents().keepFor(), properties.outbox().cleanup().batchSize(), clock);
    }
}
