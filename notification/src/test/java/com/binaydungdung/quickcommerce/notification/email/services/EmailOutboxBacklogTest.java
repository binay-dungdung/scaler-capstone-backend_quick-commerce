package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository.WaitingEmails;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Runs against real Postgres, because the numbers come from one query over the outbox table. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class EmailOutboxBacklogTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification");
    }

    @Autowired
    private OutboxEmailRepository outbox;
    @Autowired
    private EntityManager entityManager;

    private final MeterRegistry meters = new SimpleMeterRegistry();
    private final MovableClock clock = new MovableClock(NOW);

    @Test
    void gaugesWhenNotCheckedYetShouldBeUnknown() {
        new EmailOutboxBacklog(outbox, meters, clock);

        assertThat(waiting()).isNaN();
        assertThat(oldestAgeSeconds()).isNaN();
    }

    @Test
    void checkWhenOutboxIsEmptyShouldReportNothingWaiting() {
        new EmailOutboxBacklog(outbox, meters, clock).check();

        assertThat(waiting()).isZero();
        assertThat(oldestAgeSeconds()).isZero();
    }

    @Test
    void checkShouldCountUnsentEmailsAndOldestWait() {
        queue(NOW.minus(Duration.ofMinutes(10)));
        queue(NOW.minus(Duration.ofMinutes(1)));
        failed(NOW.minus(Duration.ofHours(2)));

        new EmailOutboxBacklog(outbox, meters, clock).check();

        assertThat(waiting()).isEqualTo(2);
        assertThat(oldestAgeSeconds()).isEqualTo(600);
    }

    @Test
    void oldestAgeShouldKeepGrowingBetweenChecks() {
        queue(NOW.minus(Duration.ofMinutes(10)));
        new EmailOutboxBacklog(outbox, meters, clock).check();

        clock.moveBy(Duration.ofSeconds(30));

        assertThat(oldestAgeSeconds()).isEqualTo(630);
    }

    @Test
    void checkWhenOldestWasSentShouldMeasureNextOne() {
        OutboxEmail oldest = queue(NOW.minus(Duration.ofMinutes(10)));
        queue(NOW.minus(Duration.ofMinutes(1)));
        EmailOutboxBacklog backlog = new EmailOutboxBacklog(outbox, meters, clock);
        backlog.check();

        outbox.deleteSent(oldest.getId(), 0);
        backlog.check();

        assertThat(waiting()).isOne();
        assertThat(oldestAgeSeconds()).isEqualTo(60);
    }

    @Test
    void checkWhenQueryFailsShouldKeepLastNumbers() {
        OutboxEmailRepository brokenOutbox = mock(OutboxEmailRepository.class);
        when(brokenOutbox.findWaiting())
                .thenReturn(waitingEmails(3, NOW.minus(Duration.ofMinutes(5))))
                .thenThrow(new DataAccessResourceFailureException("database down"));
        EmailOutboxBacklog backlog = new EmailOutboxBacklog(brokenOutbox, meters, clock);
        backlog.check();

        clock.moveBy(Duration.ofMinutes(1));
        backlog.check();

        assertThat(waiting()).isEqualTo(3);
        assertThat(oldestAgeSeconds()).isEqualTo(360);
    }

    private double waiting() {
        return meters.get("notification.email.outbox.waiting").gauge().value();
    }

    private double oldestAgeSeconds() {
        return meters.get("notification.email.outbox.waiting.oldest.age").timeGauge().value(TimeUnit.SECONDS);
    }

    private OutboxEmail queue(Instant createdAt) {
        OutboxEmail email = outbox.save(OutboxEmail.create(
                new EmailMessage("binay@example.com", "Confirm your email for Quick Commerce", "Open this link"),
                createdAt));
        entityManager.flush();
        return email;
    }

    private void failed(Instant createdAt) {
        OutboxEmail email = queue(createdAt);
        outbox.markFailed(email.getId(), 0, createdAt.plus(Duration.ofHours(1)), "IllegalStateException: down");
        entityManager.clear();
    }

    private static WaitingEmails waitingEmails(long total, Instant oldestCreatedAt) {
        return new WaitingEmails() {
            @Override
            public long getTotal() {
                return total;
            }

            @Override
            public Instant getOldestCreatedAt() {
                return oldestCreatedAt;
            }
        };
    }
}