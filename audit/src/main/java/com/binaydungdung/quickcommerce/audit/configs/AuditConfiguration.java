package com.binaydungdung.quickcommerce.audit.configs;

import com.binaydungdung.quickcommerce.audit.api.AuditService;
import com.binaydungdung.quickcommerce.audit.repositories.AuditRecordRepository;
import com.binaydungdung.quickcommerce.audit.services.AuditPartitions;
import com.binaydungdung.quickcommerce.audit.services.DefaultAuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(AuditProperties.class)
public class AuditConfiguration {

    @Bean
    AuditRecordRepository auditRecordRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        return new AuditRecordRepository(jdbc, objectMapper);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    AuditPartitions auditPartitions(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                    AuditProperties properties, Clock clock) {
        return new AuditPartitions(jdbc, new TransactionTemplate(transactionManager), properties.keepFor(),
                properties.partitions().monthsAhead(), clock);
    }

    @Bean
    AuditService auditService(AuditRecordRepository records, AuditPartitions partitions, Clock clock,
                              MeterRegistry meters) {
        return new DefaultAuditService(records, partitions, clock, meters);
    }
}
