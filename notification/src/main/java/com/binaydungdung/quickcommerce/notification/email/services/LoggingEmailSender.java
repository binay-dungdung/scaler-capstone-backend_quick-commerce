package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Used until the app is connected to an email provider. It sends nothing. At INFO it logs only the subject, because a
 * body can hold a one-time link that works like a password and an address is personal data. At DEBUG it logs the
 * whole email, which is how a developer gets the registration link on a local machine.
 */
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    @Override
    public void send(EmailMessage message) {
        log.info("No email provider is set up, so this email was not sent: {}", message.subject());
        log.debug("Email to {}\nSubject: {}\n\n{}", message.to(), message.subject(), message.body());
    }
}