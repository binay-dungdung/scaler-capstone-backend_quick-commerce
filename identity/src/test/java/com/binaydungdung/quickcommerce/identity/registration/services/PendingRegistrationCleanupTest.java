package com.binaydungdung.quickcommerce.identity.registration.services;

import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.registration.models.PendingRegistration;
import com.binaydungdung.quickcommerce.identity.registration.repositories.PendingRegistrationRepository;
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
class PendingRegistrationCleanupTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final Duration KEEP_FOR = Duration.ofDays(7);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "identity");
    }

    @Autowired
    private PendingRegistrationRepository pendingRegistrations;
    @Autowired
    private EntityManager entityManager;

    private int count;

    @Test
    void deleteExpiredShouldDeleteRegistrationsExpiredBeforeKeepForWhetherConfirmedOrNot() {
        registration(NOW.minus(Duration.ofDays(8)));
        PendingRegistration oldConfirmed = registration(NOW.minus(Duration.ofDays(9)));
        pendingRegistrations.markConfirmed(oldConfirmed.getId(), oldConfirmed.getCreatedAt().plusSeconds(60));
        PendingRegistration recentlyExpired = registration(NOW.minus(Duration.ofDays(6)));
        PendingRegistration stillValid = registration(NOW.plus(Duration.ofHours(1)));

        int deleted = cleanup(100).deleteExpired();

        assertThat(deleted).isEqualTo(2);
        assertThat(pendingRegistrations.findAll()).extracting(PendingRegistration::getId)
                .containsExactlyInAnyOrder(recentlyExpired.getId(), stillValid.getId());
    }

    @Test
    void deleteExpiredShouldKeepDeletingBatchesUntilNothingLeft() {
        for (int i = 0; i < 5; i++) {
            registration(NOW.minus(Duration.ofDays(10)));
        }

        assertThat(cleanup(2).deleteExpired()).isEqualTo(5);
        assertThat(pendingRegistrations.count()).isZero();
    }

    private PendingRegistrationCleanup cleanup(int batchSize) {
        return new PendingRegistrationCleanup(pendingRegistrations, KEEP_FOR, batchSize,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private PendingRegistration registration(Instant expiresAt) {
        count++;
        PendingRegistration registration = PendingRegistration.create("binay+" + count + "@example.com",
                new PasswordHash("$2a$10$hash"), "Binay", "%064d".formatted(count),
                expiresAt.minus(Duration.ofHours(24)), expiresAt);
        pendingRegistrations.saveReplacingUnconfirmed(registration);
        entityManager.flush();
        entityManager.clear();
        return registration;
    }
}