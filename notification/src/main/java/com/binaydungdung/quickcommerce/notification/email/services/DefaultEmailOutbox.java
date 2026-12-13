package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Saves the email as an outbox row. {@link EmailOutboxSender} sends it once the caller's transaction has committed. */
public class DefaultEmailOutbox implements EmailOutbox {

    private final OutboxEmailRepository outbox;
    private final Clock clock;

    public DefaultEmailOutbox(OutboxEmailRepository outbox, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(EmailMessage message) {
        outbox.save(OutboxEmail.create(message, clock.instant()));
    }
}
