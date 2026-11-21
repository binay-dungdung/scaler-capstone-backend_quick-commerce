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

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

public class DefaultAuthenticationService implements AuthenticationService {

    static final int MIN_PASSWORD_LENGTH = 8;
    static final int MAX_PASSWORD_BYTES = 72;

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
        Account account = Account.register(AccountId.newId(), email,
                passwordHasher.hash(command.rawPassword()), command.displayName(), now);
        accounts.save(account);
        events.publish(AccountRegistered.of(account.id(), account.email(), account.displayName(), now));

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
        if (!passwordHasher.matches(command.rawPassword(), found.get().passwordHash())) {
            return Result.failure(new AuthenticationFailure.InvalidCredentials());
        }
        Account account = found.get();
        if (account.isLocked()) {
            return Result.failure(new AuthenticationFailure.AccountLocked());
        }
        if (passwordHasher.needsRehash(account.passwordHash())) {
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
            endSession(presented.accountId(), presented.sessionId());
            return Result.failure(new AuthenticationFailure.RefreshTokenReuseDetected(presented.accountId()));
        }
        if (presented.isExpired(clock.instant()) || !sessions.isActive(presented.sessionId())) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        }

        Optional<Account> account = accounts.findById(presented.accountId());
        if (account.isEmpty() || account.get().isLocked()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        }
        return rotateTokenPair(account.get(), presented);
    }

    @Override
    public void logout(AccountId accountId, SessionId sessionId) {
        endSession(accountId, sessionId);
    }

    @Override
    public Result<Integer, AuthenticationFailure> revokeAllSessions(AccountId accountId) {
        int revoked = sessions.revokeAllForAccount(accountId, clock.instant());
        refreshTokens.revokeAllForAccount(accountId);
        return Result.success(revoked);
    }

    @Override
    public boolean isSessionActive(SessionId sessionId) {
        return sessions.isActive(sessionId);
    }

    private TokenPair startSession(Account account, ClientInfo client) {
        Instant now = clock.instant();
        Session session = sessions.save(Session.start(account.id(), client, now));

        String rawRefreshToken = tokenIssuer.newRefreshToken();
        Instant refreshExpiresAt = now.plus(tokenIssuer.refreshTokenTtl());
        refreshTokens.save(RefreshTokenRecord.issue(
                account.id(), session.id(), tokenIssuer.hashRefreshToken(rawRefreshToken), now, refreshExpiresAt));

        return newTokenPair(account, session.id(), rawRefreshToken, refreshExpiresAt);
    }

    private void endSession(AccountId accountId, SessionId sessionId) {
        if (sessions.revoke(sessionId, accountId, clock.instant())) {
            refreshTokens.revokeAllForSession(sessionId);
        }
    }

    private Result<TokenPair, AuthenticationFailure> rotateTokenPair(Account account, RefreshTokenRecord presented) {
        String rawRefreshToken = tokenIssuer.newRefreshToken();
        Instant now = clock.instant();
        Instant refreshExpiresAt = now.plus(tokenIssuer.refreshTokenTtl());

        RefreshTokenRecord rotated = RefreshTokenRecord.rotateFrom(
                presented, tokenIssuer.hashRefreshToken(rawRefreshToken), now, refreshExpiresAt);
        if (!refreshTokens.markReplaced(presented.id(), rotated.id())) {
            endSession(presented.accountId(), presented.sessionId());
            return Result.failure(new AuthenticationFailure.RefreshTokenReuseDetected(presented.accountId()));
        }
        presented.markReplacedBy(rotated.id());
        refreshTokens.save(rotated);
        sessions.updateLastUsedAt(presented.sessionId(), now);

        return Result.success(newTokenPair(account, presented.sessionId(), rawRefreshToken, refreshExpiresAt));
    }

    private TokenPair newTokenPair(Account account, SessionId sessionId, String rawRefreshToken,
                                   Instant refreshExpiresAt) {
        IssuedAccessToken accessToken = tokenIssuer.issueAccessToken(account, sessionId);
        return new TokenPair(accessToken.token(), accessToken.expiresAt(), rawRefreshToken, refreshExpiresAt);
    }
}