package com.binaydungdung.quickcommerce.messaging.configs;

import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.messaging.services.OutboxBacklog;
import com.binaydungdung.quickcommerce.messaging.services.OutboxCleanup;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.messaging.services.OutboxTracing;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Clock;

/** The jobs that send the outbox to Kafka, watch its backlog and delete sent events. They run on the main server. */
@Configuration
public class OutboxJobsConfiguration {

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
