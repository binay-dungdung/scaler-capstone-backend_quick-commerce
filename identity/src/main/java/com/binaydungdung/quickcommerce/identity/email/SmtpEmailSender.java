package com.binaydungdung.quickcommerce.identity.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;

/**
 * Sends a plain text email through the SMTP server set in spring.mail. A 5xx answer to the recipient or to the message
 * means the server refused this email for good, so it is thrown as {@link EmailRejectedException}, and so is an
 * address that is not valid. Everything else is thrown as it is, because it may pass on a later try: timeouts,
 * refused connections, 4xx answers, and a refused login or sender address, which point at our settings and not at
 * this email.
 */
public class SmtpEmailSender implements EmailSender {

    private static final String SENDER_COMMAND = "MAIL FROM";

    private final JavaMailSender mailSender;
    private final InternetAddress from;

    public SmtpEmailSender(JavaMailSender mailSender, InternetAddress from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @Override
    public void send(EmailMessage message) {
        MimeMessage mimeMessage;
        try {
            mimeMessage = toMimeMessage(message);
        } catch (MessagingException e) {
            throw new EmailRejectedException("The email could not be written: " + e.getMessage(), e);
        }
        try {
            mailSender.send(mimeMessage);
        } catch (MailException e) {
            Optional<MessagingException> refusal = permanentRefusal(e);
            if (refusal.isPresent()) {
                throw new EmailRejectedException(
                        "Refused by the email server: " + refusal.get().getMessage().strip(), e);
            }
            throw e;
        }
    }

    private MimeMessage toMimeMessage(EmailMessage message) throws MessagingException {
        MimeMessage mimeMessage = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, StandardCharsets.UTF_8.name());
        helper.setFrom(from);
        helper.setTo(new InternetAddress(message.to(), true));
        helper.setSubject(message.subject());
        helper.setText(message.body());
        return mimeMessage;
    }

    /** Looks through every exception the send left behind for a 5xx answer to the recipient or to the message. */
    private static Optional<MessagingException> permanentRefusal(MailException e) {
        Deque<Throwable> toCheck = new ArrayDeque<>();
        toCheck.add(e);
        if (e instanceof MailSendException sendFailure) {
            toCheck.addAll(sendFailure.getFailedMessages().values());
        }
        Set<Throwable> checked = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!toCheck.isEmpty()) {
            Throwable next = toCheck.poll();
            if (!checked.add(next)) {
                continue;
            }
            if (next instanceof SMTPAddressFailedException recipient && isPermanent(recipient.getReturnCode())) {
                return Optional.of(recipient);
            }
            if (next instanceof SMTPSendFailedException send && isPermanent(send.getReturnCode())
                    && !send.getCommand().startsWith(SENDER_COMMAND)) {
                return Optional.of(send);
            }
            if (next.getCause() != null) {
                toCheck.add(next.getCause());
            }
        }
        return Optional.empty();
    }

    private static boolean isPermanent(int smtpReturnCode) {
        return smtpReturnCode >= 500 && smtpReturnCode < 600;
    }
}