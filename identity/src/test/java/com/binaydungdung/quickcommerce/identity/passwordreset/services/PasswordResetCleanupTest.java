package com.binaydungdung.quickcommerce.identity.passwordreset.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.passwordreset.models.PasswordReset;
import com.binaydungdung.quickcommerce.identity.passwordreset.repositories.PasswordResetRepository;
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
class PasswordResetCleanupTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final Duration KEEP_FOR = Duration.ofDays(7);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "identity");
    }

    @Autowired
    private AccountRepository accounts;
    @Autowired
    private PasswordResetRepository passwordResets;
    @Autowired
    private EntityManager entityManager;

    private int count;

    @Test
    void deleteExpiredShouldDeleteResetsExpiredBeforeKeepForWhetherUsedOrNot() {
        reset(NOW.minus(Duration.ofDays(8)));
        PasswordReset oldUsed = reset(NOW.minus(Duration.ofDays(9)));
        passwordResets.markUsed(oldUsed.getId(), oldUsed.getCreatedAt().plusSeconds(60));
        PasswordReset recentlyExpired = reset(NOW.minus(Duration.ofDays(6)));
        PasswordReset stillValid = reset(NOW.plus(Duration.ofMinutes(10)));

        int deleted = cleanup(100).deleteExpired();

        assertThat(deleted).isEqualTo(2);
        assertThat(passwordResets.findAll()).extracting(PasswordReset::getId)
                .containsExactlyInAnyOrder(recentlyExpired.getId(), stillValid.getId());
    }

    @Test
    void deleteExpiredShouldKeepDeletingBatchesUntilNothingLeft() {
        for (int i = 0; i < 5; i++) {
            reset(NOW.minus(Duration.ofDays(10)));
        }

        assertThat(cleanup(2).deleteExpired()).isEqualTo(5);
        assertThat(passwordResets.count()).isZero();
    }

    private PasswordResetCleanup cleanup(int batchSize) {
        return new PasswordResetCleanup(passwordResets, KEEP_FOR, batchSize, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** Each reset gets its own account, because an account has at most one unused reset. */
    private PasswordReset reset(Instant expiresAt) {
        count++;
        Account account = accounts.save(Account.register("binay+" + count + "@example.com",
                new PasswordHash("$2a$10$hash"), "Binay", expiresAt.minus(Duration.ofDays(1))));
        entityManager.flush();
        PasswordReset reset = PasswordReset.create(account.getId(), "%064d".formatted(count),
                expiresAt.minus(Duration.ofMinutes(30)), expiresAt);
        passwordResets.saveReplacingUnused(reset);
        entityManager.flush();
        entityManager.clear();
        return reset;
    }
}