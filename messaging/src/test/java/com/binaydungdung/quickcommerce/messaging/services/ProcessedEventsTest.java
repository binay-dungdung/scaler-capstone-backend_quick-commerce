package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.MessagingTestSupport;
import com.binaydungdung.quickcommerce.messaging.api.ProcessedEvents;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ProcessedEventsTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MessagingTestSupport.register(registry);
    }

    @Autowired
    private ProcessedEvents processedEvents;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID eventId = UUID.randomUUID();

    @Test
    void markProcessedShouldBeTrueOnlyTheFirstTimeForEachConsumer() {
        assertThat(mark("order-emails", eventId)).isTrue();
        assertThat(mark("order-emails", eventId)).isFalse();
        assertThat(mark("audit-log", eventId)).isTrue();
    }

    @Test
    void markProcessedWhenTransactionRollsBackShouldLetEventBeHandledAgain() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            processedEvents.markProcessed("order-emails", eventId);
            status.setRollbackOnly();
        });

        assertThat(mark("order-emails", eventId)).isTrue();
    }

    @Test
    void markProcessedWhenNoTransactionShouldThrowException() {
        assertThatThrownBy(() -> processedEvents.markProcessed("order-emails", eventId))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private boolean mark(String consumer, UUID id) {
        return new TransactionTemplate(transactionManager).execute(status ->
                processedEvents.markProcessed(consumer, id));
    }
}
