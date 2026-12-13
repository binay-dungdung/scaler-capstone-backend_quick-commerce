package com.binaydungdung.quickcommerce.notification.testing;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.services.EmailSender;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keeps every email instead of sending it, so a test can read the registration link. */
public class RecordingEmailSender implements EmailSender {

    private static final Pattern TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]+)");

    private final List<EmailMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(EmailMessage message) {
        sent.add(message);
    }

    public List<EmailMessage> sentTo(String email) {
        return sent.stream().filter(message -> message.to().equals(email)).toList();
    }

    /** The token from the newest registration link sent to the email. */
    public String lastTokenSentTo(String email) {
        List<EmailMessage> messages = sentTo(email);
        if (messages.isEmpty()) {
            throw new AssertionError("no email was sent to " + email);
        }
        Matcher matcher = TOKEN.matcher(messages.get(messages.size() - 1).body());
        if (!matcher.find()) {
            throw new AssertionError("the last email to " + email + " has no registration link");
        }
        return matcher.group(1);
    }

    public void clear() {
        sent.clear();
    }
}