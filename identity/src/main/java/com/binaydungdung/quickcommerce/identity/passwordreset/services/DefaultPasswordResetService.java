package com.binaydungdung.quickcommerce.identity.passwordreset.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.PasswordResetService;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.RequestPasswordResetCommand;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.ResetPasswordCommand;
import com.binaydungdung.quickcommerce.identity.password.services.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.password.services.PasswordRules;
import com.binaydungdung.quickcommerce.identity.passwordreset.configs.PasswordResetProperties;
import com.binaydungdung.quickcommerce.identity.passwordreset.models.PasswordReset;
import com.binaydungdung.quickcommerce.identity.passwordreset.repositories.PasswordResetRepository;
import com.binaydungdung.quickcommerce.identity.registration.services.DefaultRegistrationService;
import com.binaydungdung.quickcommerce.identity.token.services.RandomTokens;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Asking for a reset answers the same way for every email, and the difference only reaches the owner's inbox: an
 * account gets a link, a locked account gets a note that it is locked, and an email without an account gets a note
 * saying so. Each case queues one email in the same transaction, so they also take about the same time.
 *
 * <p>Setting the new password marks the link as used before anything else, so two requests with one link cannot both
 * change the password. The account row is locked while the password changes, so a login that checked the old
 * password at the same time cannot start a session afterwards. Every session ends, so whoever knew the old password
 * is logged out everywhere. The change is written to the audit log as done by the account.
 */
@Service
@Transactional
public class DefaultPasswordResetService implements PasswordResetService {

    private final AccountRepository accounts;
    private final PasswordResetRepository passwordResets;
    private final AuthenticationService authenticationService;
    private final PasswordHasher passwordHasher;
    private final EmailOutbox emailOutbox;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final URI linkUrl;
    private final Duration linkValidFor;

    public DefaultPasswordResetService(
        AccountRepository accounts,
        PasswordResetRepository passwordResets,
        AuthenticationService authenticationService,
        PasswordHasher passwordHasher,
        EmailOutbox emailOutbox,
        DomainEventPublisher events,
        Clock clock,
        PasswordResetProperties properties
    ) {
        this.accounts = accounts;
        this.passwordResets = passwordResets;
        this.authenticationService = authenticationService;
        this.passwordHasher = passwordHasher;
        this.emailOutbox = emailOutbox;
        this.events = events;
        this.clock = clock;
        this.linkUrl = properties.linkUrl();
        this.linkValidFor = properties.linkValidFor();
    }

    @Override
    public void requestPasswordReset(RequestPasswordResetCommand command) {
        String email = Account.normaliseEmail(command.email());
        Optional<Account> found = accounts.findByEmail(email);
        if (found.isEmpty()) {
            emailOutbox.add(noAccountEmail(email));
            return;
        }
        Account account = found.get();
        if (account.isLocked()) {
            emailOutbox.add(lockedAccountEmail(email));
            return;
        }

        String rawToken = RandomTokens.newToken();
        Instant now = clock.instant();
        passwordResets.saveReplacingUnused(
                PasswordReset.create(account.getId(), RandomTokens.hash(rawToken), now, now.plus(linkValidFor)));
        emailOutbox.add(resetEmail(email, rawToken));
    }

    @Override
    public Result<Void, AuthenticationFailure> resetPassword(ResetPasswordCommand command) {
        Optional<AuthenticationFailure.WeakPassword> weak = PasswordRules.check(command.rawPassword());
        if (weak.isPresent()) {
            return Result.failure(weak.get());
        }
        if (command.rawToken() == null || command.rawToken().isBlank()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        }
        Optional<PasswordReset> found = passwordResets.findByTokenHash(RandomTokens.hash(command.rawToken()));
        if (found.isEmpty() || passwordResets.markUsed(found.get().getId(), clock.instant()) != 1) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        }

        accounts.lockById(found.get().getAccountId());
        Optional<Account> account = accounts.findById(found.get().getAccountId());
        if (account.isEmpty()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        }
        if (account.get().isLocked()) {
            return Result.failure(new AuthenticationFailure.AccountLocked());
        }
        account.get().changePassword(passwordHasher.hash(command.rawPassword()));
        accounts.save(account.get());
        authenticationService.revokeAllSessions(new AccountId(account.get().getId()));
        emailOutbox.add(passwordChangedEmail(account.get().getEmail()));
        UUID accountId = account.get().getId();
        events.publish(AuditRecorded.byAccount(accountId, "account.password-reset", AuditTarget.of("account", accountId),
                Map.of(), clock.instant()));
        return Result.success(null);
    }

    private EmailMessage resetEmail(String email, String rawToken) {
        return new EmailMessage(email, "Reset your Quick Commerce password", """
                Open this link to choose a new password for your Quick Commerce account:

                %s#token=%s

                The link works once and expires in %s. Setting a new password logs you out on every device. If you \
                did not ask for this, you can ignore this email and your password stays the same.
                """.formatted(linkUrl, rawToken, DefaultRegistrationService.describe(linkValidFor)));
    }

    private static EmailMessage noAccountEmail(String email) {
        return new EmailMessage(email, "Reset your Quick Commerce password", """
                Someone, probably you, asked to reset the password of a Quick Commerce account with this email. \
                There is no account with this email, so nothing was changed. If you have an account, it may use \
                another email.

                If this was not you, you can ignore this email.
                """);
    }

    private static EmailMessage lockedAccountEmail(String email) {
        return new EmailMessage(email, "Reset your Quick Commerce password", """
                Someone, probably you, asked to reset the password of your Quick Commerce account. The account is \
                locked, so its password cannot be reset. Contact support to unlock it.

                If this was not you, you can ignore this email.
                """);
    }

    private static EmailMessage passwordChangedEmail(String email) {
        return new EmailMessage(email, "Your Quick Commerce password was changed", """
                The password of your Quick Commerce account was just changed with a reset link, and every device \
                was logged out.

                If this was not you, reset your password again at once and contact support.
                """);
    }
}