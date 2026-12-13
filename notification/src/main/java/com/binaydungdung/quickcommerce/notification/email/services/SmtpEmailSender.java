package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.exceptions.EmailRejectedException;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.NoSuchProviderException;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Date;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Sends plain text emails through the SMTP server set in spring.mail, several on one connection when the outbox has
 * a batch. A 5xx answer to the recipient or to the message means the server refused this email for good, so it is
 * thrown as {@link EmailRejectedException}, and so is an address that is not valid. Everything else is thrown as it
 * is, because it may pass on a later try: timeouts, refused connections, 4xx answers, and a refused login or sender
 * address, which point at our settings and not at this email. A refused sender address closes the connection,
 * because the server would refuse every other email on it too.
 */
public class SmtpEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailSender.class);

    private static final String DEFAULT_PROTOCOL = "smtp";
    private static final String SENDER_COMMAND = "MAIL FROM";

    private final JavaMailSenderImpl mailSender;
    private final InternetAddress from;
    private final Clock clock;

    public SmtpEmailSender(JavaMailSenderImpl mailSender, InternetAddress from, Clock clock) {
        this.mailSender = mailSender;
        this.from = from;
        this.clock = clock;
    }

    @Override
    public void send(EmailMessage message) {
        try (EmailConnection connection = connect()) {
            connection.send(message);
        }
    }

    @Override
    public EmailConnection connect() {
        Transport transport;
        try {
            transport = mailSender.getSession().getTransport(
                    mailSender.getProtocol() == null ? DEFAULT_PROTOCOL : mailSender.getProtocol());
        } catch (NoSuchProviderException e) {
            throw new IllegalStateException("No mail transport for protocol " + mailSender.getProtocol(), e);
        }
        String username = StringUtils.hasLength(mailSender.getUsername()) ? mailSender.getUsername() : null;
        try {
            transport.connect(mailSender.getHost(), mailSender.getPort(), username,
                    username == null ? null : mailSender.getPassword());
        } catch (AuthenticationFailedException e) {
            throw new MailAuthenticationException("The email server refused the login: " + e.getMessage(), e);
        } catch (MessagingException e) {
            throw new MailSendException("Could not connect to the email server: " + e.getMessage(), e);
        }
        return new SmtpConnection(transport);
    }

    private MimeMessage toMimeMessage(EmailMessage message) throws MessagingException {
        MimeMessage mimeMessage = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, StandardCharsets.UTF_8.name());
        helper.setFrom(from);
        helper.setTo(new InternetAddress(message.to(), true));
        helper.setSubject(message.subject());
        helper.setText(message.body());
        helper.setSentDate(Date.from(clock.instant()));
        mimeMessage.saveChanges();
        return mimeMessage;
    }

    private final class SmtpConnection implements EmailConnection {

        private final Transport transport;
        private boolean open = true;

        private SmtpConnection(Transport transport) {
            this.transport = transport;
        }

        @Override
        public void send(EmailMessage message) {
            if (!open) {
                throw new IllegalStateException("The connection to the email server is closed");
            }
            MimeMessage mimeMessage;
            try {
                mimeMessage = toMimeMessage(message);
            } catch (MessagingException e) {
                throw new EmailRejectedException("The email could not be written: " + e.getMessage(), e);
            }
            try {
                transport.sendMessage(mimeMessage, mimeMessage.getAllRecipients());
            } catch (MessagingException e) {
                Optional<MessagingException> refusal = find(e, SmtpEmailSender::isPermanentRefusal);
                if (refusal.isPresent()) {
                    throw new EmailRejectedException(
                            "Refused by the email server: " + refusal.get().getMessage().strip(), e);
                }
                if (find(e, SmtpEmailSender::isSenderRefusal).isPresent() || !transport.isConnected()) {
                    close();
                }
                throw new MailSendException("The email server did not take the email: " + e.getMessage(), e);
            }
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            if (!open) {
                return;
            }
            open = false;
            try {
                transport.close();
            } catch (MessagingException e) {
                log.debug("Closing the connection to the email server failed", e);
            }
        }
    }

    /** Looks through every exception the send left behind, which JavaMail chains as causes. */
    private static Optional<MessagingException> find(MessagingException e, Predicate<MessagingException> test) {
        Deque<Throwable> toCheck = new ArrayDeque<>();
        toCheck.add(e);
        Set<Throwable> checked = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!toCheck.isEmpty()) {
            Throwable next = toCheck.poll();
            if (!checked.add(next)) {
                continue;
            }
            if (next instanceof MessagingException messagingException && test.test(messagingException)) {
                return Optional.of(messagingException);
            }
            if (next.getCause() != null) {
                toCheck.add(next.getCause());
            }
        }
        return Optional.empty();
    }

    /** A 5xx answer to the recipient or to the message. */
    private static boolean isPermanentRefusal(MessagingException e) {
        if (e instanceof SMTPAddressFailedException recipient) {
            return isPermanent(recipient.getReturnCode());
        }
        return e instanceof SMTPSendFailedException send && isPermanent(send.getReturnCode())
                && !send.getCommand().startsWith(SENDER_COMMAND);
    }

    private static boolean isSenderRefusal(MessagingException e) {
        return e instanceof SMTPSendFailedException send && send.getCommand().startsWith(SENDER_COMMAND);
    }

    private static boolean isPermanent(int smtpReturnCode) {
        return smtpReturnCode >= 500 && smtpReturnCode < 600;
    }
}