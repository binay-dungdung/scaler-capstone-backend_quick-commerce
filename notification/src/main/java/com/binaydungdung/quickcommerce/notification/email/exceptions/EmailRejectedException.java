package com.binaydungdung.quickcommerce.notification.email.exceptions;

import com.binaydungdung.quickcommerce.notification.email.services.EmailSender;

/**
 * Thrown by an {@link EmailSender} when this email can never be delivered, for example because the email server said
 * the recipient does not exist. Sending it again would fail the same way, so the outbox gives up on it at once.
 */
public class EmailRejectedException extends RuntimeException {

    public EmailRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}