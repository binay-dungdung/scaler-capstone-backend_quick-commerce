package com.binaydungdung.quickcommerce.identity.account.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.models.RoleChange;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.account.repositories.RoleChangeRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.ChangeRoleCommand;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeDetails;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeFailure;
import com.binaydungdung.quickcommerce.identity.api.account.RoleListener;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A role change locks the account row first, the same lock a login takes, so a login running at the same time either
 * sees the change or starts its session before it, and in that case the session is ended with the others when a role
 * is taken away. The history row and the audit record are saved in the same transaction as the change.
 */
@Service
@Transactional(readOnly = true)
public class DefaultAccountService implements AccountService {

    private static final Logger log = LoggerFactory.getLogger(DefaultAccountService.class);

    private final AccountRepository accounts;
    private final RoleChangeRepository roleChanges;
    private final AuthenticationService authenticationService;
    private final ObjectProvider<RoleListener> roleListeners;
    private final DomainEventPublisher events;
    private final Clock clock;

    public DefaultAccountService(AccountRepository accounts, RoleChangeRepository roleChanges,
                                 AuthenticationService authenticationService,
                                 ObjectProvider<RoleListener> roleListeners,
                                 DomainEventPublisher events, Clock clock) {
        this.accounts = accounts;
        this.roleChanges = roleChanges;
        this.authenticationService = authenticationService;
        this.roleListeners = roleListeners;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public Optional<AccountDetails> findAccount(AccountId accountId) {
        return accounts.findById(accountId.value()).map(DefaultAccountService::details);
    }

    @Override
    public Optional<AccountDetails> findAccountByEmail(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        return accounts.findByEmail(Account.normaliseEmail(email)).map(DefaultAccountService::details);
    }

    @Override
    @Transactional
    public Result<AccountDetails, RoleChangeFailure> grantRole(ChangeRoleCommand command) {
        Account account = lockAndLoad(command.accountId()).orElse(null);
        if (account == null || account.isDeleted()) {
            return Result.failure(new RoleChangeFailure.AccountNotFound(command.accountId()));
        }
        if (account.grantRole(command.role())) {
            Instant now = clock.instant();
            roleChanges.save(RoleChange.granted(account.getId(), command.role(), command.changedBy().value(), now));
            audit(command, "account.role-granted", now);
            log.info("Account {} was given {} by {}", account.getId(), command.role(), command.changedBy().value());
        }
        return Result.success(details(account));
    }

    @Override
    @Transactional
    public Result<AccountDetails, RoleChangeFailure> revokeRole(ChangeRoleCommand command) {
        if (command.role() == Role.PLATFORM_ADMIN && command.accountId().equals(command.changedBy())) {
            return Result.failure(new RoleChangeFailure.CannotRevokeOwnAdminRole(command.accountId()));
        }
        Account account = lockAndLoad(command.accountId()).orElse(null);
        if (account == null) {
            return Result.failure(new RoleChangeFailure.AccountNotFound(command.accountId()));
        }
        if (!account.revokeRole(command.role())) {
            return Result.success(details(account));
        }
        Instant now = clock.instant();
        roleChanges.save(RoleChange.revoked(account.getId(), command.role(), command.changedBy().value(), now));
        audit(command, "account.role-revoked", now);
        AccountDetails changed = details(account);
        accounts.flush();
        authenticationService.revokeAllSessions(command.accountId());
        roleListeners.orderedStream().forEach(listener -> listener.roleRevoked(command.accountId(), command.role()));
        log.info("Account {} lost {}, taken by {}; its sessions were ended", account.getId(), command.role(),
                command.changedBy().value());
        return Result.success(changed);
    }

    @Override
    public List<RoleChangeDetails> listRoleChanges(AccountId accountId, int limit) {
        return roleChanges.findByAccountIdOrderByChangedAtDescIdDesc(accountId.value(), PageRequest.of(0, limit))
                .stream()
                .map(change -> new RoleChangeDetails(change.getRole(), change.getChange(),
                        new AccountId(change.getChangedBy()), change.getChangedAt()))
                .toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean holdsRole(AccountId accountId, Role role) {
        if (accounts.lockForShare(accountId.value()).isEmpty()) {
            return false;
        }
        return accounts.findById(accountId.value()).map(account -> account.hasRole(role)).orElse(false);
    }

    private void audit(ChangeRoleCommand command, String action, Instant now) {
        events.publish(AuditRecorded.byAccount(command.changedBy().value(), action,
                AuditTarget.of("account", command.accountId().value()), Map.of("role", command.role().name()), now));
    }

    /** The row is locked before it is read, so the roles read are the ones stored now. */
    private Optional<Account> lockAndLoad(AccountId accountId) {
        if (accounts.lockById(accountId.value()).isEmpty()) {
            return Optional.empty();
        }
        return accounts.findById(accountId.value());
    }

    public static AccountDetails details(Account account) {
        return new AccountDetails(new AccountId(account.getId()), account.getEmail(), account.getDisplayName(),
                account.getMobileNumber(), account.getRoles(), account.isLocked(), account.isDeleted(),
                account.getCreatedAt());
    }
}
