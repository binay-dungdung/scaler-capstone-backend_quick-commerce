package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against real Postgres, because the cleanup is a native DELETE statement. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class EmailOutboxCleanupTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final Duration KEEP_FOR = Duration.ofDays(7);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification");
    }

    @Autowired
    private OutboxEmailRepository outbox;
    @Autowired
    private EntityManager entityManager;

    @Test
    void deleteOldShouldDeleteOnlyEmailsGivenUpBeforeKeepFor() {
        failed(NOW.minus(Duration.ofDays(8)));
        OutboxEmail recentlyFailed = failed(NOW.minus(Duration.ofDays(6)));
        OutboxEmail waiting = queued(NOW.minus(Duration.ofDays(30)));

        int deleted = cleanup(100).deleteFailed();

        assertThat(deleted).isOne();
        assertThat(outbox.findAll()).extracting(OutboxEmail::getId)
                .containsExactlyInAnyOrder(recentlyFailed.getId(), waiting.getId());
    }

    @Test
    void deleteOldShouldKeepDeletingBatchesUntilNothingLeft() {
        for (int i = 0; i < 5; i++) {
            failed(NOW.minus(Duration.ofDays(10)));
        }

        assertThat(cleanup(2).deleteFailed()).isEqualTo(5);
        assertThat(outbox.count()).isZero();
    }

    private EmailOutboxCleanup cleanup(int batchSize) {
        return new EmailOutboxCleanup(outbox, KEEP_FOR, batchSize, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private OutboxEmail queued(Instant createdAt) {
        OutboxEmail email = outbox.save(OutboxEmail.create(
                new EmailMessage("binay@example.com", "Confirm your email for Quick Commerce", "Open this link"),
                createdAt));
        entityManager.flush();
        return email;
    }

    private OutboxEmail failed(Instant failedAt) {
        OutboxEmail email = queued(failedAt.minus(Duration.ofHours(1)));
        outbox.markFailed(email.getId(), 0, failedAt, "IllegalStateException: mail server down");
        entityManager.clear();
        return email;
    }
}