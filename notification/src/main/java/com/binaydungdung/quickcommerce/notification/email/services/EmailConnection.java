package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;

/**
 * A connection to the email provider for sending several emails one after another. {@link #send} fails the way
 * {@link EmailSender#send} does. After a failure, {@link #isOpen} tells whether the next email can still go out on this
 * connection, or whether the provider is gone or refuses every email, so the rest should wait.
 */
public interface EmailConnection extends AutoCloseable {

    void send(EmailMessage message);

    boolean isOpen();

    @Override
    void close();
}