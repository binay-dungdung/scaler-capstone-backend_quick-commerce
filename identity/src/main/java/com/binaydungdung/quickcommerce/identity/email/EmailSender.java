package com.binaydungdung.quickcommerce.identity.email;

/**
 * Delivers an email. A failure is thrown, and the caller decides whether the person may see it. An
 * {@link EmailRejectedException} means trying again cannot help. Any other exception may pass on a later try.
 */
public interface EmailSender {

    void send(EmailMessage message);
}