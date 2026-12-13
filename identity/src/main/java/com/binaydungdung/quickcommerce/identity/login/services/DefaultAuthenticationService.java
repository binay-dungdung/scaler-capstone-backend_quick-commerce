package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.login.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.AccountRegistered;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.login.configs.SessionProperties;
import com.binaydungdung.quickcommerce.identity.login.models.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.login.repositories.RefreshTokenRepository;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.password.services.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.password.services.PasswordRules;
import com.binaydungdung.quickcommerce.identity.token.models.IssuedAccessToken;
import com.binaydungdung.quickcommerce.identity.token.services.TokenIssuer;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Every login, failed login of an existing account, logout and new account is also written to the audit log, in the
 * same transaction. A failed login names the account only when the password was right or the account exists, never
 * the email typed, which may be someone else's or a password typed into the wrong box.
 */
@Service
@Transactional
public class DefaultAuthenticationService implements AuthenticationService {

    static final String UNIQUE_EMAIL_CONSTRAINT = "uq_accounts_email";

    private final AccountRepository accounts;
    private final RefreshTokenRepository refreshTokens;
    private final SessionRepository sessions;
    private final SessionStatusCache sessionCache;
    private final PasswordHasher passwordHasher;
    private final TokenIssuer tokenIssuer;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final int maxActiveSessions;
    private final PasswordHash unknownAccountHash;

    public DefaultAuthenticationService(
        AccountRepository accounts,
        RefreshTokenRepository refreshTokens,
        SessionRepository sessions,
        SessionStatusCache sessionCache,
        PasswordHasher passwordHasher,
        TokenIssuer tokenIssuer,
        DomainEventPublisher events,
        Clock clock,
        SessionProperties sessionProperties
    ) {
        this.accounts = accounts;
        this.refreshTokens = refreshTokens;
        this.sessions = sessions;
        this.sessionCache = sessionCache;
        this.passwordHasher = passwordHasher;
        this.tokenIssuer = tokenIssuer;
        this.events = events;
        this.clock = clock;
        this.maxActiveSessions = sessionProperties.maxActivePerAccount();
        this.unknownAccountHash = passwordHasher.hash("unknown-account-placeholder");
    }

    @Override
    public Result<TokenPair, AuthenticationFailure> register(RegisterAccountCommand command) {
        Optional<AuthenticationFailure.WeakPassword> weak = PasswordRules.check(command.rawPassword());
        if (weak.isPresent()) {
            return Result.failure(weak.get());
        }
        return registerWithPasswordHash(command.email(), passwordHasher.hash(command.rawPassword()),
            command.displayName(), command.client());
    }

    /**
     * Creates the account with a password that was checked and hashed earlier, and logs it in. Registration uses this
     * once the emailed link is opened. It is not on AuthenticationService because no other module has a hash to pass.
     */
    public Result<TokenPair, AuthenticationFailure> registerWithPasswordHash(
            String rawEmail, PasswordHash passwordHash, String displayName, ClientInfo client
    ) {
        String email = Account.normaliseEmail(rawEmail);
        if (accounts.existsByEmail(email)) {
            return Result.failure(new AuthenticationFailure.EmailAlreadyRegistered(email));
        }
        Instant now = clock.instant();
        Account account = Account.register(email, passwordHash, displayName, now);
        try {
            accounts.saveAndFlush(account);
        } catch (DataIntegrityViolationException e) {
            if (!isDuplicateEmail(e)) {
                throw e;
            }
            rollBackCurrentTransaction();
            return Result.failure(new AuthenticationFailure.EmailAlreadyRegistered(email));
        }
        events.publish(AccountRegistered.of(new AccountId(account.getId()), account.getEmail(),
                account.getDisplayName(), now));
        audit(account.getId(), "account.registered", Map.of("method", "email"));
        return Result.success(startSession(account, client));
    }

    @Override
    public Result<TokenPair, AuthenticationFailure> login(LoginCommand command) {
        if (command.email() == null || command.email().isBlank() || command.rawPassword() == null) {
            return Result.failure(new AuthenticationFailure.InvalidCredentials());
        }
        Optional<Account> found = accounts.findByEmail(Account.normaliseEmail(command.email()));
        if (found.isEmpty()) {
            passwordHasher.matches(command.rawPassword(), unknownAccountHash);
            return Result.failure(new AuthenticationFailure.InvalidCredentials());
        }
        if (!passwordHasher.matches(command.rawPassword(), found.get().getPasswordHash())) {
            auditFailedLogin(found.get().getId(), "wrong-password");
            return Result.failure(new AuthenticationFailure.InvalidCredentials());
        }
        Account account = found.get();
        if (account.isLocked()) {
            auditFailedLogin(account.getId(), "locked");
            return Result.failure(new AuthenticationFailure.AccountLocked());
        }
        if (!passwordUnchangedSinceChecked(account)) {
            return Result.failure(new AuthenticationFailure.InvalidCredentials());
        }
        if (passwordHasher.needsRehash(account.getPasswordHash())) {
            account.changePassword(passwordHasher.hash(command.rawPassword()));
            accounts.save(account);
        }
        audit(account.getId(), "account.logged-in", Map.of("method", "password"));
        return Result.success(startSession(account, command.client()));
    }

    /**
     * Starts a session for an account that proved it has the phone of its mobile number. OTP login uses this once the
     * code is checked. It is not on AuthenticationService because only a checked code may lead here. The account row
     * is locked before it is read, so an account locked a moment ago gets no session.
     */
    public Result<TokenPair, AuthenticationFailure> loginWithCheckedCode(UUID accountId, ClientInfo client) {
        if (accounts.lockById(accountId).isEmpty()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredCode());
        }
        Optional<Account> account = accounts.findById(accountId);
        if (account.isEmpty()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredCode());
        }
        if (account.get().isLocked()) {
            auditFailedLogin(accountId, "locked");
            return Result.failure(new AuthenticationFailure.AccountLocked());
        }
        audit(accountId, "account.logged-in", Map.of("method", "otp"));
        return Result.success(startSession(account.get(), client));
    }

    /**
     * Creates an account with the mobile number as its only way to log in, and starts its first session. The caller
     * has checked a login code sent to the number and holds the number's advisory lock, so no other account can take
     * the number in the meantime.
     */
    public TokenPair signUpWithCheckedCode(MobileNumber number, String displayName, ClientInfo client) {
        Instant now = clock.instant();
        Account account = Account.signUpWithMobileNumber(number, displayName, now);
        accounts.saveAndFlush(account);
        events.publish(AccountRegistered.of(new AccountId(account.getId()), null, account.getDisplayName(), now));
        audit(account.getId(), "account.registered", Map.of("method", "mobile-number"));
        return startSession(account, client);
    }

    @Override
    public Result<TokenPair, AuthenticationFailure> refresh(RefreshCommand command) {
        if (command.rawRefreshToken() == null || command.rawRefreshToken().isBlank()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        }
        Optional<RefreshTokenRecord> found =
                refreshTokens.findByTokenHash(tokenIssuer.hashRefreshToken(command.rawRefreshToken()));
        if (found.isEmpty()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        }

        RefreshTokenRecord presented = found.get();
        if (presented.isRevoked()) {
            // A revoked token from a session that already ended (logout, logout-all, earlier reuse) is only stale.
            // From a live session it means someone else has used it, so the whole session is ended.
            if (!endSession(presented.getAccountId(), presented.getSessionId())) {
                return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
            }
            auditReuse(presented);
            return Result.failure(reuseDetected(presented));
        }
        if (presented.isExpired(clock.instant()) || !sessions.isActive(presented.getSessionId())) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        }

        Optional<Account> account = accounts.findById(presented.getAccountId());
        if (account.isEmpty() || account.get().isLocked()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        }
        return rotateTokenPair(account.get(), presented);
    }

    @Override
    public void logout(AccountId accountId, SessionId sessionId) {
        if (endSession(accountId.value(), sessionId.value())) {
            audit(accountId.value(), "account.logged-out", Map.of("sessionId", sessionId.value().toString()));
        }
    }

    @Override
    public Result<Integer, AuthenticationFailure> revokeAllSessions(AccountId accountId) {
        Instant now = clock.instant();
        int revoked = sessions.revokeAllForAccount(accountId.value(), now);
        refreshTokens.revokeAllForAccount(accountId.value());
        List<UUID> ended = sessions.findIdsRevokedAt(accountId.value(), now);
        afterCommit(() -> ended.forEach(sessionCache::rememberEnded));
        if (revoked > 0) {
            events.publish(AuditRecorded.of("account.sessions-ended", AuditTarget.of("account", accountId.value()),
                    Map.of("count", String.valueOf(revoked)), now));
        }
        return Result.success(revoked);
    }

    /**
     * Runs on every authenticated request. It joins a caller's transaction but never starts one, so a cache hit
     * does not take a database connection. On a miss the repository runs its own read-only query.
     */
    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public boolean isSessionActive(SessionId sessionId) {
        UUID id = sessionId.value();
        return switch (sessionCache.status(id)) {
            case ACTIVE -> true;
            case ENDED -> false;
            case UNKNOWN -> {
                boolean active = sessions.isActive(id);
                if (active) {
                    sessionCache.rememberActive(id);
                } else {
                    sessionCache.rememberEnded(id);
                }
                yield active;
            }
        };
    }

    /**
     * The password is checked without a lock, because the check is slow. A password reset can commit in that time.
     * Locking the account row and reading the hash again makes sure the checked password is still the account's, so a
     * login with the old password cannot start a session after the reset ended every session. The lock is held to the
     * end of the login, so the rehash below cannot overwrite a new password either.
     */
    private boolean passwordUnchangedSinceChecked(Account account) {
        return accounts.lockAndGetPasswordHash(account.getId())
                .filter(account.getPasswordHash().encodedValue()::equals)
                .isPresent();
    }

    private static boolean isDuplicateEmail(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation
            && UNIQUE_EMAIL_CONSTRAINT.equals(violation.getConstraintName());
    }

    /**
     * The failed insert has already marked the transaction for rollback. Marking it here as well makes the
     * commit roll back quietly instead of throwing UnexpectedRollbackException, so the caller still gets the
     * EmailAlreadyRegistered result. Unit tests call the service without a transaction.
     */
    private static void rollBackCurrentTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }

    private TokenPair startSession(Account account, ClientInfo client) {
        accounts.lockById(account.getId());
        makeRoomForNewSession(account.getId());

        Instant now = clock.instant();
        Session session = sessions.save(Session.start(account.getId(), client, now));

        String rawRefreshToken = tokenIssuer.newRefreshToken();
        Instant refreshExpiresAt = now.plus(tokenIssuer.refreshTokenTtl());
        refreshTokens.save(RefreshTokenRecord.issue(account.getId(), session.getId(),
                tokenIssuer.hashRefreshToken(rawRefreshToken), now, refreshExpiresAt));

        return newTokenPair(account, session.getId(), rawRefreshToken, refreshExpiresAt);
    }

    /**
     * Ends the least recently used sessions so that, with the new one, the account has at most maxActiveSessions.
     * The caller holds the account lock, so a login running at the same time cannot count the same sessions.
     */
    private void makeRoomForNewSession(UUID accountId) {
        List<UUID> active = sessions.findActiveIdsMostRecentFirst(accountId);
        active.stream()
            .skip(maxActiveSessions - 1)
            .forEach(sessionId -> endSession(accountId, sessionId));
    }

    private boolean endSession(UUID accountId, UUID sessionId) {
        if (sessions.revoke(sessionId, accountId, clock.instant()) != 1) {
            return false;
        }
        refreshTokens.revokeAllForSession(sessionId);
        afterCommit(() -> sessionCache.rememberEnded(sessionId));
        return true;
    }

    /**
     * Redis is written only once the database change is committed, so a rolled-back logout never marks a live
     * session as ended. Unit tests call the service without a transaction, so the action runs at once.
     */
    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private void audit(UUID accountId, String action, Map<String, String> details) {
        events.publish(AuditRecorded.byAccount(accountId, action, AuditTarget.of("account", accountId), details,
                clock.instant()));
    }

    /** Done by the app, which ended the session; the request carries the IP of whoever presented the old token. */
    /** Whoever tried may not be the account's owner, so the actor is left to the request: no one is signed in. */
    private void auditFailedLogin(UUID accountId, String reason) {
        events.publish(AuditRecorded.of("account.login-failed", AuditTarget.of("account", accountId),
                Map.of("reason", reason), clock.instant()));
    }

    private void auditReuse(RefreshTokenRecord presented) {
        events.publish(AuditRecorded.of("account.refresh-token-reused",
                AuditTarget.of("account", presented.getAccountId()),
                Map.of("sessionId", presented.getSessionId().toString()), clock.instant()));
    }

    private static AuthenticationFailure reuseDetected(RefreshTokenRecord presented) {
        return new AuthenticationFailure.RefreshTokenReuseDetected(new AccountId(presented.getAccountId()));
    }

    private Result<TokenPair, AuthenticationFailure> rotateTokenPair(Account account, RefreshTokenRecord presented) {
        String rawRefreshToken = tokenIssuer.newRefreshToken();
        Instant now = clock.instant();
        Instant refreshExpiresAt = now.plus(tokenIssuer.refreshTokenTtl());

        RefreshTokenRecord rotated = RefreshTokenRecord.rotateFrom(
                presented, tokenIssuer.hashRefreshToken(rawRefreshToken), now, refreshExpiresAt);
        if (refreshTokens.markReplaced(presented.getId(), rotated.getId()) != 1) {
            if (endSession(presented.getAccountId(), presented.getSessionId())) {
                auditReuse(presented);
            }
            return Result.failure(reuseDetected(presented));
        }
        presented.markReplacedBy(rotated.getId());
        refreshTokens.save(rotated);
        sessions.updateLastUsedAt(presented.getSessionId(), now);

        return Result.success(newTokenPair(account, presented.getSessionId(), rawRefreshToken, refreshExpiresAt));
    }

    private TokenPair newTokenPair(Account account, UUID sessionId, String rawRefreshToken,
                                   Instant refreshExpiresAt) {
        IssuedAccessToken accessToken = tokenIssuer.issueAccessToken(account, new SessionId(sessionId));
        return new TokenPair(accessToken.token(), accessToken.expiresAt(), rawRefreshToken, refreshExpiresAt);
    }
}