package com.binaydungdung.quickcommerce.identity.account.services;

import com.binaydungdung.quickcommerce.identity.account.configs.AccountDeletionProperties;
import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.models.RoleChange;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.account.repositories.RoleChangeRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeleted;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionFailure;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionListener;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleListener;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.otp.repositories.OtpCodeRepository;
import com.binaydungdung.quickcommerce.identity.passwordreset.repositories.PasswordResetRepository;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Everything happens in one transaction that first locks the account row, the same lock login and role changes take,
 * so no login can start a session and no role can be given while the account is being deleted. Then, in order: every
 * listener may refuse; staff roles are taken away and every {@link RoleListener} told, as when an admin takes them;
 * every session ends, and its row is deleted with its refresh tokens; codes and password reset links are deleted; the
 * row is emptied; every {@link AccountDeletionListener} is told; and the deletion is published and written to the
 * audit log. The goodbye email goes to the address read before the row was emptied.
 */
@Service
@Transactional
public class DefaultAccountDeletionService implements AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(DefaultAccountDeletionService.class);

    private final AccountRepository accounts;
    private final RoleChangeRepository roleChanges;
    private final SessionRepository sessions;
    private final OtpCodeRepository otpCodes;
    private final PasswordResetRepository passwordResets;
    private final AuthenticationService authenticationService;
    private final ObjectProvider<RoleListener> roleListeners;
    private final ObjectProvider<AccountDeletionListener> deletionListeners;
    private final EmailOutbox emailOutbox;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final Duration loginWithin;

    public DefaultAccountDeletionService(AccountRepository accounts, RoleChangeRepository roleChanges,
                                         SessionRepository sessions, OtpCodeRepository otpCodes,
                                         PasswordResetRepository passwordResets,
                                         AuthenticationService authenticationService,
                                         ObjectProvider<RoleListener> roleListeners,
                                         ObjectProvider<AccountDeletionListener> deletionListeners,
                                         EmailOutbox emailOutbox, DomainEventPublisher events, Clock clock,
                                         AccountDeletionProperties properties) {
        this.accounts = accounts;
        this.roleChanges = roleChanges;
        this.sessions = sessions;
        this.otpCodes = otpCodes;
        this.passwordResets = passwordResets;
        this.authenticationService = authenticationService;
        this.roleListeners = roleListeners;
        this.deletionListeners = deletionListeners;
        this.emailOutbox = emailOutbox;
        this.events = events;
        this.clock = clock;
        this.loginWithin = properties.loginWithin();
    }

    @Override
    public Result<AccountDetails, AccountDeletionFailure> deleteOwnAccount(AccountId accountId, SessionId sessionId) {
        Instant now = clock.instant();
        boolean recentLogin = sessions.findById(sessionId.value())
                .filter(session -> session.getAccountId().equals(accountId.value()))
                .filter(Session::isActive)
                .filter(session -> !session.getCreatedAt().isBefore(now.minus(loginWithin)))
                .isPresent();
        if (!recentLogin) {
            return Result.failure(new AccountDeletionFailure.RecentLoginRequired(loginWithin));
        }
        return delete(accountId, accountId, now);
    }

    @Override
    public Result<AccountDetails, AccountDeletionFailure> deleteAccount(AccountId accountId, AccountId deletedBy) {
        return delete(accountId, deletedBy, clock.instant());
    }

    private Result<AccountDetails, AccountDeletionFailure> delete(AccountId accountId, AccountId deletedBy,
                                                                  Instant now) {
        Account account = lockAndLoad(accountId).orElse(null);
        if (account == null) {
            return Result.failure(new AccountDeletionFailure.AccountNotFound(accountId));
        }
        if (account.isDeleted()) {
            return Result.success(DefaultAccountService.details(account));
        }
        if (account.hasRole(Role.PLATFORM_ADMIN)) {
            return Result.failure(new AccountDeletionFailure.PlatformAdmin(accountId));
        }
        Optional<AccountDeletionBlocker> blocker = deletionListeners.orderedStream()
                .map(listener -> listener.checkDeletion(accountId))
                .flatMap(Optional::stream)
                .findFirst();
        if (blocker.isPresent()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return Result.failure(new AccountDeletionFailure.Blocked(blocker.get()));
        }

        String email = account.getEmail();
        String displayName = account.getDisplayName();
        Set<Role> staffRoles = staffRoles(account);
        staffRoles.forEach(role -> {
            account.revokeRole(role);
            roleChanges.save(RoleChange.revoked(account.getId(), role, deletedBy.value(), now));
        });
        accounts.flush();
        authenticationService.revokeAllSessions(accountId);
        staffRoles.forEach(role -> roleListeners.orderedStream()
                .forEach(listener -> listener.roleRevoked(accountId, role)));

        Account current = accounts.findById(accountId.value()).orElseThrow();
        if (current.getMobileNumber() != null) {
            otpCodes.deleteLoginCodes(current.getMobileNumber());
        }
        otpCodes.deleteByAccountId(accountId.value());
        passwordResets.deleteByAccountId(accountId.value());
        sessions.deleteByAccountId(accountId.value());

        current = accounts.findById(accountId.value()).orElseThrow();
        current.delete(now);
        accounts.saveAndFlush(current);
        if (email != null) {
            emailOutbox.add(goodbyeEmail(email, displayName, !deletedBy.equals(accountId)));
        }
        deletionListeners.orderedStream().forEach(listener -> listener.accountDeleted(accountId));
        events.publish(AccountDeleted.of(accountId, deletedBy, now));
        events.publish(AuditRecorded.byAccount(deletedBy.value(), "account.deleted",
                AuditTarget.of("account", accountId.value()),
                Map.of("by", deletedBy.equals(accountId) ? "self" : "admin"), now));
        log.info("Account {} was deleted by {}", accountId.value(), deletedBy.value());
        return Result.success(DefaultAccountService.details(current));
    }

    private Optional<Account> lockAndLoad(AccountId accountId) {
        if (accounts.lockById(accountId.value()).isEmpty()) {
            return Optional.empty();
        }
        return accounts.findById(accountId.value());
    }

    private static Set<Role> staffRoles(Account account) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        roles.addAll(account.getRoles());
        roles.remove(Role.CUSTOMER);
        return roles;
    }

    private static EmailMessage goodbyeEmail(String email, String displayName, boolean bySupport) {
        return new EmailMessage(email, "Your Quick Commerce account was deleted", """
                Hi %s,

                Your Quick Commerce account was deleted%s. Your email address, mobile number, name and the delivery \
                addresses of your orders were removed, and you were logged out on every device.

                We keep your past orders without your address, because records of sales must be kept. You can sign \
                up again with this email at any time; it starts a new, empty account.

                If you did not ask for this, contact support.
                """.formatted(displayName, bySupport ? " by our support team, as you asked" : " as you asked"));
    }
}
