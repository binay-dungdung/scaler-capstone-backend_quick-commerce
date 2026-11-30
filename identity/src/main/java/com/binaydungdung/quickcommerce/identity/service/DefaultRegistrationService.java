package com.binaydungdung.quickcommerce.identity.service;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.ConfirmRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.api.RegistrationService;
import com.binaydungdung.quickcommerce.identity.api.StartRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.PendingRegistration;
import com.binaydungdung.quickcommerce.identity.email.EmailMessage;
import com.binaydungdung.quickcommerce.identity.email.EmailSender;
import com.binaydungdung.quickcommerce.identity.registration.RegistrationProperties;
import com.binaydungdung.quickcommerce.identity.repository.AccountRepository;
import com.binaydungdung.quickcommerce.identity.repository.PendingRegistrationRepository;
import com.binaydungdung.quickcommerce.identity.security.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.security.PasswordRules;
import com.binaydungdung.quickcommerce.identity.security.RandomTokens;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Register stores the email, the password hash and the display name as a pending registration and emails a link. The
 * account is created only when the link is opened, which proves the person owns the email. Register answers the same
 * way for a new email and for one that already has an account, and the difference only reaches the owner's inbox: a
 * new email gets the link, a registered one gets a note that the account already exists. The password is hashed in
 * both cases, so the slow step takes the same time either way.
 */
@Service
@Transactional
public class DefaultRegistrationService implements RegistrationService {

    private static final Logger log = LoggerFactory.getLogger(DefaultRegistrationService.class);

    private final AccountRepository accounts;
    private final PendingRegistrationRepository pendingRegistrations;
    private final DefaultAuthenticationService authenticationService;
    private final PasswordHasher passwordHasher;
    private final EmailSender emailSender;
    private final Clock clock;
    private final URI linkUrl;
    private final Duration linkValidFor;

    public DefaultRegistrationService(
        AccountRepository accounts,
        PendingRegistrationRepository pendingRegistrations,
        DefaultAuthenticationService authenticationService,
        PasswordHasher passwordHasher,
        EmailSender emailSender,
        Clock clock,
        RegistrationProperties properties
    ) {
        this.accounts = accounts;
        this.pendingRegistrations = pendingRegistrations;
        this.authenticationService = authenticationService;
        this.passwordHasher = passwordHasher;
        this.emailSender = emailSender;
        this.clock = clock;
        this.linkUrl = properties.linkUrl();
        this.linkValidFor = properties.linkValidFor();
    }

    @Override
    public Result<Void, AuthenticationFailure> startRegistration(StartRegistrationCommand command) {
        Optional<AuthenticationFailure.WeakPassword> weak = PasswordRules.check(command.rawPassword());
        if (weak.isPresent()) {
            return Result.failure(weak.get());
        }
        PasswordHash passwordHash = passwordHasher.hash(command.rawPassword());
        String email = Account.normaliseEmail(command.email());
        if (accounts.existsByEmail(email)) {
            sendAfterCommit(alreadyRegisteredEmail(email));
            return Result.success(null);
        }

        String rawToken = RandomTokens.newToken();
        Instant now = clock.instant();
        pendingRegistrations.saveReplacingUnconfirmed(PendingRegistration.create(email, passwordHash,
                command.displayName(), RandomTokens.hash(rawToken), now, now.plus(linkValidFor)));
        sendAfterCommit(confirmationEmail(email, rawToken));
        return Result.success(null);
    }

    /**
     * The registration is marked as confirmed before the account is created, so two requests with the same link cannot
     * both create one. If creating the account fails, the whole transaction rolls back and the link stays as it was.
     */
    @Override
    public Result<TokenPair, AuthenticationFailure> confirmRegistration(ConfirmRegistrationCommand command) {
        if (command.rawToken() == null || command.rawToken().isBlank()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRegistrationLink());
        }
        Optional<PendingRegistration> found =
                pendingRegistrations.findByTokenHash(RandomTokens.hash(command.rawToken()));
        if (found.isEmpty() || pendingRegistrations.markConfirmed(found.get().getId(), clock.instant()) != 1) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRegistrationLink());
        }

        PendingRegistration registration = found.get();
        Result<TokenPair, AuthenticationFailure> registered = authenticationService.registerWithPasswordHash(
                registration.getEmail(), registration.getPasswordHash(), registration.getDisplayName(),
                command.client());
        if (registered.isFailure()) {
            rollBackCurrentTransaction();
        }
        return registered;
    }

    private EmailMessage confirmationEmail(String email, String rawToken) {
        return new EmailMessage(email, "Confirm your email for Quick Commerce", """
                Open this link to confirm your email and start using your Quick Commerce account:

                %s#token=%s

                The link works once and expires in %s. Until then you cannot log in. If you did not create an \
                account, you can ignore this email and no account will be made.
                """.formatted(linkUrl, rawToken, describe(linkValidFor)));
    }

    private static EmailMessage alreadyRegisteredEmail(String email) {
        return new EmailMessage(email, "You already have a Quick Commerce account", """
                Someone, probably you, tried to create a Quick Commerce account with this email. You already have \
                an account, so nothing was changed. Log in with this email instead.

                If this was not you, you can ignore this email.
                """);
    }

    private static String describe(Duration duration) {
        long hours = duration.toHours();
        if (hours > 0 && duration.equals(Duration.ofHours(hours))) {
            return hours == 1 ? "1 hour" : hours + " hours";
        }
        long minutes = duration.toMinutes();
        return minutes == 1 ? "1 minute" : minutes + " minutes";
    }

    /**
     * The email goes out only once the transaction is committed, so a rolled-back request never sends a link that does
     * not work. A failed send is logged and not passed on: the response must look the same whatever happened, and the
     * person can register again.
     */
    private void sendAfterCommit(EmailMessage message) {
        Runnable send = () -> {
            try {
                emailSender.send(message);
            } catch (RuntimeException e) {
                log.error("Could not send the email \"{}\"", message.subject(), e);
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send.run();
            }
        });
    }

    /** Unit tests call the service without a transaction. */
    private static void rollBackCurrentTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }
}