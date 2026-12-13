package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository.WaitingEvents;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OutboxBacklogTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final MeterRegistry meters = new SimpleMeterRegistry();
    private final MovableClock clock = new MovableClock(NOW);
    private final OutboxBacklog backlog = new OutboxBacklog(outbox, meters, clock);

    @Test
    void gaugesWhenNotCheckedYetShouldBeUnknown() {
        assertThat(waiting()).isNaN();
        assertThat(oldestAgeSeconds()).isNaN();
    }

    @Test
    void checkShouldReportWaitingEventsAndAgeThatKeepsGrowing() {
        when(outbox.findWaitingSummary()).thenReturn(waiting(3, NOW.minusSeconds(40)));

        backlog.check();

        assertThat(waiting()).isEqualTo(3);
        assertThat(oldestAgeSeconds()).isEqualTo(40);
        clock.moveBy(Duration.ofSeconds(20));
        assertThat(oldestAgeSeconds()).isEqualTo(60);
    }

    @Test
    void checkWhenNothingWaitsShouldReportZeroAge() {
        when(outbox.findWaitingSummary()).thenReturn(waiting(0, null));

        backlog.check();

        assertThat(waiting()).isZero();
        assertThat(oldestAgeSeconds()).isZero();
    }

    @Test
    void checkWhenDatabaseFailsShouldKeepLastNumbers() {
        when(outbox.findWaitingSummary()).thenReturn(waiting(2, NOW.minusSeconds(10)))
                .thenThrow(new DataAccessResourceFailureException("database down"));

        backlog.check();
        backlog.check();

        assertThat(waiting()).isEqualTo(2);
        assertThat(oldestAgeSeconds()).isEqualTo(10);
    }

    private double waiting() {
        return meters.get("messaging.outbox.waiting").gauge().value();
    }

    private double oldestAgeSeconds() {
        return meters.get("messaging.outbox.waiting.oldest.age").timeGauge().value(TimeUnit.SECONDS);
    }

    private static WaitingEvents waiting(long total, Instant oldest) {
        return new WaitingEvents() {
            @Override
            public long getTotal() {
                return total;
            }

            @Override
            public Instant getOldestCreatedAt() {
                return oldest;
            }
        };
    }
}
