package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.exceptions.EmailRejectedException;

/**
 * Delivers an email. A failure is thrown, and the caller decides whether the person may see it. An
 * {@link EmailRejectedException} means trying again cannot help. Any other exception may pass on a later try.
 */
public interface EmailSender {

    void send(EmailMessage message);

    /**
     * Opens a connection for sending several emails. A failure to connect is thrown and means no email can be sent
     * right now. The default sends each email on its own and stays open.
     */
    default EmailConnection connect() {
        return new EmailConnection() {

            @Override
            public void send(EmailMessage message) {
                EmailSender.this.send(message);
            }

            @Override
            public boolean isOpen() {
                return true;
            }

            @Override
            public void close() {
            }
        };
    }
}