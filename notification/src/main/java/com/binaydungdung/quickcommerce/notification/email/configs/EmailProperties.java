package com.binaydungdung.quickcommerce.notification.email.configs;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * sender picks how emails leave the app: log, the default, only writes them to the log, and smtp sends them through
 * the server set in spring.mail. from is the sender address, for example {@code Quick Commerce <no-reply@example.com>}.
 * smtp needs it, and a value that is not a valid address stops the app at startup.
 */
@ConfigurationProperties("notification.email")
public record EmailProperties(Sender sender, String from) {

    public enum Sender {
        LOG,
        SMTP
    }

    public EmailProperties {
        sender = sender == null ? Sender.LOG : sender;
        from = from == null || from.isBlank() ? null : from.strip();
        if (from == null && sender == Sender.SMTP) {
            throw new IllegalArgumentException("notification.email.from must be set when notification.email.sender is smtp");
        }
        if (from != null) {
            parse(from);
        }
    }

    public InternetAddress fromAddress() {
        if (from == null) {
            throw new IllegalStateException("notification.email.from is not set");
        }
        return parse(from);
    }

    private static InternetAddress parse(String address) {
        try {
            return new InternetAddress(address, true);
        } catch (AddressException e) {
            throw new IllegalArgumentException("notification.email.from is not a valid email address", e);
        }
    }
}