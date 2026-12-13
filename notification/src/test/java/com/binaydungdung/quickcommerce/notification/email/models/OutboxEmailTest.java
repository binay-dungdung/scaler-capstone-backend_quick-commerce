package com.binaydungdung.quickcommerce.notification.email.models;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboxEmailTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final EmailMessage MESSAGE =
            new EmailMessage("binay@example.com", "Confirm your email for Quick Commerce", "Open this link");

    @Test
    void createShouldBeDueAtOnceWithNoAttempts() {
        OutboxEmail email = OutboxEmail.create(MESSAGE, NOW);

        assertThat(email.getId()).isNotNull();
        assertThat(email.getCreatedAt()).isEqualTo(NOW);
        assertThat(email.getNextAttemptAt()).isEqualTo(NOW);
        assertThat(email.getAttempts()).isZero();
        assertThat(email.getFailedAt()).isNull();
        assertThat(email.toMessage()).isEqualTo(MESSAGE);
        assertThat(email.isNew()).isTrue();
    }

    @Test
    void claimShouldCountAttemptAndMoveNextAttemptPastLease() {
        OutboxEmail email = OutboxEmail.create(MESSAGE, NOW);

        email.claim(NOW.plusSeconds(10), Duration.ofMinutes(5));
        email.claim(NOW.plusSeconds(400), Duration.ofMinutes(5));

        assertThat(email.getAttempts()).isEqualTo(2);
        assertThat(email.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(400).plus(Duration.ofMinutes(5)));
    }

    @Test
    void createWhenRecipientOrSubjectTooLongShouldThrowException() {
        String longAddress = "b".repeat(250) + "@example.com";
        assertThatThrownBy(() -> OutboxEmail.create(new EmailMessage(longAddress, "Subject", "Body"), NOW))
                .hasMessage("to must be at most 254 characters");
        assertThatThrownBy(() -> OutboxEmail.create(
                new EmailMessage("binay@example.com", "s".repeat(201), "Body"), NOW))
                .hasMessage("subject must be at most 200 characters");
    }
}