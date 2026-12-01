package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.email.EmailMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An email waiting in the outbox. It is stored in the same transaction as the change it is about, so it is sent if and
 * only if that change is committed. A sender claims it by moving nextAttemptAt forward by a lease and counting the
 * attempt. The row is deleted once the email is sent. If the outbox gives up, failedAt is set and the body is erased,
 * because a body can hold a one-time link.
 */
@Entity
@Table(schema = "identity", name = "email_outbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEmail extends NewEntityTracking {

    public static final int MAX_SUBJECT_LENGTH = 200;
    public static final int MAX_ERROR_LENGTH = 500;

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false, length = Account.MAX_EMAIL_LENGTH)
    private String recipient;

    @Column(nullable = false, updatable = false, length = MAX_SUBJECT_LENGTH)
    private String subject;

    @Column(columnDefinition = "text")
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "failed_at")
    private Instant failedAt;

    private OutboxEmail(UUID id, EmailMessage message, Instant now) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(message, "message must not be null");
        if (message.to().length() > Account.MAX_EMAIL_LENGTH) {
            throw new IllegalArgumentException("to must be at most " + Account.MAX_EMAIL_LENGTH + " characters");
        }
        if (message.subject().length() > MAX_SUBJECT_LENGTH) {
            throw new IllegalArgumentException("subject must be at most " + MAX_SUBJECT_LENGTH + " characters");
        }
        this.recipient = message.to();
        this.subject = message.subject();
        this.body = message.body();
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.nextAttemptAt = now;
    }

    /** The email is due at once. */
    public static OutboxEmail create(EmailMessage message, Instant now) {
        return new OutboxEmail(UUID.randomUUID(), message, now);
    }

    /**
     * Counts an attempt and keeps other senders away until the lease ends. If this sender stops before it records the
     * result, another sender tries again after the lease, so an email can be sent twice but is never lost.
     */
    public void claim(Instant now, Duration leaseFor) {
        if (failedAt != null) {
            throw new IllegalStateException("the outbox gave up on this email");
        }
        attempts++;
        nextAttemptAt = now.plus(leaseFor);
    }

    public EmailMessage toMessage() {
        if (body == null) {
            throw new IllegalStateException("the body was erased when the outbox gave up on this email");
        }
        return new EmailMessage(recipient, subject, body);
    }
}