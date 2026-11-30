package com.binaydungdung.quickcommerce.identity.email;

/** Delivers an email. A failure is thrown, and the caller decides whether the person may see it. */
public interface EmailSender {

    void send(EmailMessage message);
}