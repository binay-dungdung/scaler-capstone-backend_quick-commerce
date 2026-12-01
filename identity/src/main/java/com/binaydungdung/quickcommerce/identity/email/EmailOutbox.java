package com.binaydungdung.quickcommerce.identity.email;

import com.binaydungdung.quickcommerce.identity.domain.OutboxEmail;
import com.binaydungdung.quickcommerce.identity.repository.OutboxEmailRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Queues an email in the caller's transaction. It is sent by {@link EmailOutboxSender} after the transaction commits,
 * and never if it rolls back. Without a transaction there is nothing to tie the email to, so adding one fails.
 */
public class EmailOutbox {

    private final OutboxEmailRepository outbox;
    private final Clock clock;

    public EmailOutbox(OutboxEmailRepository outbox, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void add(EmailMessage message) {
        outbox.save(OutboxEmail.create(message, clock.instant()));
    }
}