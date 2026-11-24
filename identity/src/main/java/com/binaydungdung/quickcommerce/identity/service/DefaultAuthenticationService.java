package com.binaydungdung.quickcommerce.identity.service;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.event.AccountRegistered;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.domain.Session;
import com.binaydungdung.quickcommerce.identity.repository.AccountRepository;
import com.binaydungdung.quickcommerce.identity.repository.RefreshTokenRepository;
import com.binaydungdung.quickcommerce.identity.repository.SessionRepository;
import com.binaydungdung.quickcommerce.identity.security.IssuedAccessToken;
import com.binaydungdung.quickcommerce.identity.security.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.security.TokenIssuer;
import com.binaydungdung.quickcommerce.shareddomain.event.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class DefaultAuthenticationService implements AuthenticationService {

    static final int MIN_PASSWORD_LENGTH = 8;
    static final int MAX_PASSWORD_BYTES = 72;
    static final String UNIQUE_EMAIL_CONSTRAINT = "uq_accounts_email";

    private final AccountRepository accounts;
    private final RefreshTokenRepository refreshTokens;
    private final SessionRepository sessions;
    private final PasswordHasher passwordHasher;
    private final TokenIssuer tokenIssuer;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final PasswordHash unknownAccountHash;

    public DefaultAuthenticationService(AccountRepository accounts,
                                        RefreshTokenRepository refreshTokens,
                                        SessionRepository sessions,
                                        PasswordHasher passwordHasher,
                                        TokenIssuer tokenIssuer,
                                        DomainEventPublisher events,
                                        Clock clock) {
        this.accounts = accounts;
        this.refreshTokens = refreshTokens;
        this.sessions = sessions;
        this.passwordHasher = passwordHasher;
        this.tokenIssuer = tokenIssuer;
        this.events = events;
        this.clock = clock;
        this.unknownAccountHash = passwordHasher.hash("unknown-account-placeholder");
    }

    @Override
    public Result<TokenPair, AuthenticationFailure> register(RegisterAccountCommand command) {
        if (command.rawPassword() == null || command.rawPassword().length() < MIN_PASSWORD_LENGTH) {
            return Result.failure(new AuthenticationFailure.WeakPassword(
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters"));
        }
        if (command.rawPassword().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            return Result.failure(new AuthenticationFailure.WeakPassword(
                    "Password must be at most " + MAX_PASSWORD_BYTES + " bytes"));
        }
        String email = Account.normaliseEmail(command.email());
        if (accounts.existsByEmail(email)) {
            return Result.failure(new AuthenticationFailure.EmailAlreadyRegistered(email));
        }

        Instant now = clock.instant();
        Account account = Account.register(email, passwordHasher.hash(command.rawPassword()),
                command.displayName(), now);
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

        return Result.success(startSession(account, command.client()));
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
            return Result.failure(new AuthenticationFailure.InvalidCredentials());
        }
        Account account = found.get();
        if (account.isLocked()) {
            return Result.failure(new AuthenticationFailure.AccountLocked());
        }
        if (passwordHasher.needsRehash(account.getPasswordHash())) {
            account.changePassword(passwordHasher.hash(command.rawPassword()));
            accounts.save(account);
        }
        return Result.success(startSession(account, command.client()));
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
//            endSession(presented.getAccountId(), presented.getSessionId());
//            return Result.failure(reuseDetected(presented));
            // A revoked token from a session that already ended (logout, logout-all, earlier reuse) is only stale.
            // From a live session it means someone else has used it, so the whole session is ended.
            return endSession(presented.getAccountId(), presented.getSessionId())
                    ? Result.failure(reuseDetected(presented))
                    : Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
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
        endSession(accountId.value(), sessionId.value());
    }

    @Override
    public Result<Integer, AuthenticationFailure> revokeAllSessions(AccountId accountId) {
        int revoked = sessions.revokeAllForAccount(accountId.value(), clock.instant());
        refreshTokens.revokeAllForAccount(accountId.value());
        return Result.success(revoked);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isSessionActive(SessionId sessionId) {
        return sessions.isActive(sessionId.value());
    }

    private static boolean isDuplicateEmail(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation
            && UNIQUE_EMAIL_CONSTRAINT.equals(violation.getConstraintName());
    }

    /**
     +     * The failed insert has already marked the transaction for rollback. Marking it here as well makes the
     +     * commit roll back quietly instead of throwing UnexpectedRollbackException, so the caller still gets the
     +     * EmailAlreadyRegistered result. Unit tests call the service without a transaction.
     +     */
    private static void rollBackCurrentTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }

    private TokenPair startSession(Account account, ClientInfo client) {
        Instant now = clock.instant();
        Session session = sessions.save(Session.start(account.getId(), client, now));

        String rawRefreshToken = tokenIssuer.newRefreshToken();
        Instant refreshExpiresAt = now.plus(tokenIssuer.refreshTokenTtl());
        refreshTokens.save(RefreshTokenRecord.issue(account.getId(), session.getId(),
                tokenIssuer.hashRefreshToken(rawRefreshToken), now, refreshExpiresAt));

        return newTokenPair(account, session.getId(), rawRefreshToken, refreshExpiresAt);
    }

    private boolean endSession(UUID accountId, UUID sessionId) {
        if (sessions.revoke(sessionId, accountId, clock.instant()) != 1) {
            return false;
        }
        refreshTokens.revokeAllForSession(sessionId);
        return true;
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
            endSession(presented.getAccountId(), presented.getSessionId());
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