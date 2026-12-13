package com.binaydungdung.quickcommerce.identity.registration.repositories;

import com.binaydungdung.quickcommerce.identity.PostgresTestBase;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.registration.models.PendingRegistration;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class PendingRegistrationRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofHours(24));

    @Autowired
    private PendingRegistrationRepository repository;
    @Autowired
    private EntityManager entityManager;

    @Test
    void findByTokenHashShouldReturnSavedRegistration() {
        PendingRegistration saved = save("binay@example.com", "first-password", "Binay", hash('a'), NOW);

        PendingRegistration found = repository.findByTokenHash(hash('a')).orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getEmail()).isEqualTo("binay@example.com");
        assertThat(found.getPasswordHash()).isEqualTo(new PasswordHash("first-password"));
        assertThat(found.getDisplayName()).isEqualTo("Binay");
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getExpiresAt()).isEqualTo(EXPIRES);
        assertThat(found.getConfirmedAt()).isNull();
        assertThat(repository.findByTokenHash(hash('b'))).isEmpty();
    }

    @Test
    void saveWhenRegisteringAgainShouldReplaceUnconfirmedRegistration() {
        PendingRegistration first = save("binay@example.com", "first-password", "Binay", hash('a'), NOW);
        save("binay@example.com", "second-password", "Binay D", hash('b'), NOW.plusSeconds(60));

        assertThat(repository.count()).isOne();
        assertThat(repository.findByTokenHash(hash('a'))).isEmpty();
        PendingRegistration newest = repository.findByTokenHash(hash('b')).orElseThrow();
        assertThat(newest.getId()).isEqualTo(first.getId());
        assertThat(newest.getPasswordHash()).isEqualTo(new PasswordHash("second-password"));
        assertThat(newest.getDisplayName()).isEqualTo("Binay D");
        assertThat(newest.getCreatedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(newest.getExpiresAt()).isEqualTo(EXPIRES.plusSeconds(60));
    }

    @Test
    void saveWhenRegistrationConfirmedShouldNotReplaceIt() {
        PendingRegistration first = save("binay@example.com", "first-password", "Binay", hash('a'), NOW);
        repository.markConfirmed(first.getId(), NOW.plusSeconds(30));

        save("binay@example.com", "second-password", "Binay", hash('b'), NOW.plusSeconds(60));

        assertThat(repository.count()).isEqualTo(2);
        assertThat(repository.findByTokenHash(hash('a')).orElseThrow().getConfirmedAt())
                .isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    void markConfirmedWhenAlreadyConfirmedShouldChangeNothing() {
        PendingRegistration saved = save("binay@example.com", "first-password", "Binay", hash('a'), NOW);

        assertThat(repository.markConfirmed(saved.getId(), NOW.plusSeconds(60))).isOne();
        assertThat(repository.markConfirmed(saved.getId(), NOW.plusSeconds(120))).isZero();
        assertThat(repository.findById(saved.getId()).orElseThrow().getConfirmedAt())
                .isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void markConfirmedWhenExpiredShouldChangeNothing() {
        PendingRegistration saved = save("binay@example.com", "first-password", "Binay", hash('a'), NOW);

        assertThat(repository.markConfirmed(saved.getId(), EXPIRES)).isZero();
        assertThat(repository.findById(saved.getId()).orElseThrow().getConfirmedAt()).isNull();
    }

    @Test
    void deleteExpiredBeforeShouldRemoveOnlyRegistrationsExpiredBeforeCutoff() {
        save("binay@example.com", "first-password", "Binay", hash('a'), NOW.minus(Duration.ofDays(9)));
        PendingRegistration recent = save("binay+recent@example.com", "first-password", "Binay", hash('b'),
                NOW.minus(Duration.ofDays(2)));

        assertThat(repository.deleteExpiredBefore(NOW.minus(Duration.ofDays(7)), 100)).isOne();
        assertThat(repository.findAll()).extracting(PendingRegistration::getId).containsExactly(recent.getId());
    }

    private PendingRegistration save(String email, String passwordHash, String displayName, String tokenHash,
                                     Instant createdAt) {
        PendingRegistration registration = PendingRegistration.create(email, new PasswordHash(passwordHash),
                displayName, tokenHash, createdAt, createdAt.plus(Duration.ofHours(24)));
        repository.saveReplacingUnconfirmed(registration);
        entityManager.flush();
        entityManager.clear();
        return registration;
    }

    private static String hash(char c) {
        return String.valueOf(c).repeat(64);
    }
}