package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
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
import com.binaydungdung.quickcommerce.identity.login.services.SessionStatusCache.Status;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.password.services.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.token.models.IssuedAccessToken;
import com.binaydungdung.quickcommerce.identity.token.services.TokenIssuer;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultAuthenticationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");
    private static final PasswordHash HASH = new PasswordHash("hashed");
    private static final PasswordHash UNKNOWN_ACCOUNT_HASH = new PasswordHash("unknown-account-hash");
    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final int MAX_ACTIVE_SESSIONS = 3;

    @Mock
    private AccountRepository accounts;
    @Mock
    private RefreshTokenRepository refreshTokens;
    @Mock
    private SessionRepository sessions;
    @Mock
    private PasswordHasher passwordHasher;
    @Mock
    private TokenIssuer tokenIssuer;
    @Mock
    private DomainEventPublisher events;
    @Mock
    private SessionStatusCache sessionCache;

    private DefaultAuthenticationService service;

    @BeforeEach
    void setUp() {
        when(passwordHasher.hash("unknown-account-placeholder")).thenReturn(UNKNOWN_ACCOUNT_HASH);
        service = new DefaultAuthenticationService(accounts, refreshTokens, sessions, sessionCache, passwordHasher,
                tokenIssuer, events, Clock.fixed(NOW, ZoneOffset.UTC),
                new SessionProperties(MAX_ACTIVE_SESSIONS, null));
    }

    @Test
    void registerWhenPasswordIsShortShouldRefuseWithoutTouchingRepository() {
        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.com", "short", "Binay", PHONE));

        assertThat(failureOf(result)).isInstanceOf(AuthenticationFailure.WeakPassword.class);
        verifyNoInteractions(accounts, events);
    }

    @Test
    void registerWhenPasswordIsLongerThan72BytesShouldRefuse() {
        String password = "é".repeat(37);

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.com", password, "Binay", PHONE));

        assertThat(failureOf(result)).isEqualTo(
                new AuthenticationFailure.WeakPassword("Password must be at most 72 bytes"));
        verifyNoInteractions(accounts, events);
    }

    @Test
    void registerWhenEmailIsTakenShouldRefuse() {
        when(accounts.existsByEmail("binay@example.com")).thenReturn(true);

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("Binay@Example.COM", "long-enough", "Binay", PHONE));

        assertThat(failureOf(result)).isEqualTo(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com"));
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void registerWhenEmailRaceIsLostShouldReturnEmailAlreadyRegistered() {
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        when(accounts.saveAndFlush(any())).thenThrow(constraintViolation("uq_accounts_email"));

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE));

        assertThat(failureOf(result)).isEqualTo(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com"));
        verifyNoInteractions(sessions, refreshTokens, events);
    }

    @Test
    void registerWhenOtherConstraintFailsShouldRethrow() {
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        DataIntegrityViolationException violation = constraintViolation("ck_accounts_status");
        when(accounts.saveAndFlush(any())).thenThrow(violation);

        assertThatThrownBy(() -> service.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)))
                .isSameAs(violation);
        verifyNoInteractions(events);
    }

    @Test
    void registerShouldSaveAccountPublishEventAndIssueTokens() {
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("Binay@Example.COM", "long-enough", "Binay", PHONE));

        TokenPair tokens = successOf(result);
        assertThat(tokens.refreshToken()).isEqualTo("refresh-1");
        assertThat(tokens.refreshTokenExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));

        ArgumentCaptor<Account> saved = ArgumentCaptor.forClass(Account.class);
        verify(accounts).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("binay@example.com");

        ArgumentCaptor<AccountRegistered> event = ArgumentCaptor.forClass(AccountRegistered.class);
        verify(events).publish(event.capture());
        assertThat(event.getValue().accountId()).isEqualTo(new AccountId(saved.getValue().getId()));
        assertThat(event.getValue().occurredAt()).isEqualTo(NOW);
    }

    @Test
    void loginWhenEmailUnknownOrPasswordWrongShouldGiveSameAnswer() {
        Account account = activeAccount();
        when(accounts.findByEmail("ghost@example.com")).thenReturn(Optional.empty());
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("wrong-password", HASH)).thenReturn(false);
        when(passwordHasher.matches("whatever", UNKNOWN_ACCOUNT_HASH)).thenReturn(false);

        AuthenticationFailure unknown = failureOf(service.login(new LoginCommand("ghost@example.com", "whatever", PHONE)));
        AuthenticationFailure wrong = failureOf(service.login(new LoginCommand("binay@example.com", "wrong-password", PHONE)));

        assertThat(unknown).isEqualTo(new AuthenticationFailure.InvalidCredentials());
        assertThat(wrong).isEqualTo(unknown);
        verify(passwordHasher).matches("whatever", UNKNOWN_ACCOUNT_HASH);
        verifyNoInteractions(refreshTokens, sessions);
    }

    @Test
    void loginWhenAccountIsLockedShouldSayLockedOnlyAfterPasswordMatches() {
        Account account = activeAccount();
        account.lock();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);

        AuthenticationFailure failure = failureOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(failure).isEqualTo(new AuthenticationFailure.AccountLocked());
    }

    @Test
    void loginWhenPasswordChangesWhileCheckedShouldFail() {
        Account account = activeAccount();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        when(accounts.lockAndGetPasswordHash(account.getId())).thenReturn(Optional.of("hash-set-by-a-reset"));

        AuthenticationFailure failure = failureOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidCredentials());
        verify(accounts, never()).save(any());
        verifyNoInteractions(refreshTokens, sessions, tokenIssuer);
    }

    @Test
    void loginWhenHashHasOlderCostShouldRehashPassword() {
        Account account = activeAccount();
        PasswordHash stronger = new PasswordHash("stronger-hash");
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubPasswordUnchanged(account);
        when(passwordHasher.needsRehash(HASH)).thenReturn(true);
        when(passwordHasher.hash("long-enough")).thenReturn(stronger);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(account.getPasswordHash()).isEqualTo(stronger);
        verify(accounts).save(account);
    }

    @Test
    void loginShouldStartSessionAndTieBothTokensToIt() {
        Account account = activeAccount();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubPasswordUnchanged(account);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        ArgumentCaptor<Session> session = ArgumentCaptor.forClass(Session.class);
        verify(sessions).save(session.capture());
        assertThat(session.getValue().getAccountId()).isEqualTo(account.getId());
        assertThat(session.getValue().getUserAgent()).isEqualTo("QuickCommerce-Android/3.2");
        assertThat(session.getValue().getIpAddress()).isEqualTo("203.0.113.7");
        assertThat(session.getValue().getCreatedAt()).isEqualTo(NOW);

        ArgumentCaptor<RefreshTokenRecord> token = ArgumentCaptor.forClass(RefreshTokenRecord.class);
        verify(refreshTokens).save(token.capture());
        assertThat(token.getValue().getSessionId()).isEqualTo(session.getValue().getId());
        verify(tokenIssuer).issueAccessToken(account, new SessionId(session.getValue().getId()));
    }

    @Test
    void loginWhenCalledTwiceShouldStartTwoSessions() {
        Account account = activeAccount();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubPasswordUnchanged(account);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        service.login(new LoginCommand("binay@example.com", "long-enough", PHONE));
        service.login(new LoginCommand("binay@example.com", "long-enough", ClientInfo.unknown()));

        ArgumentCaptor<Session> saved = ArgumentCaptor.forClass(Session.class);
        verify(sessions, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getId()).isNotEqualTo(saved.getAllValues().get(1).getId());
    }

    @Test
    void loginWhenAtSessionCapShouldEndLeastRecentlyUsedSessions() {
        Account account = activeAccount();
        UUID newest = UUID.randomUUID();
        UUID middle = UUID.randomUUID();
        UUID older = UUID.randomUUID();
        UUID oldest = UUID.randomUUID();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubPasswordUnchanged(account);
        when(sessions.findActiveIdsMostRecentFirst(account.getId())).thenReturn(List.of(newest, middle, older, oldest));
        when(sessions.revoke(older, account.getId(), NOW)).thenReturn(1);
        when(sessions.revoke(oldest, account.getId(), NOW)).thenReturn(1);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        InOrder order = inOrder(accounts, sessions);
        order.verify(accounts).lockById(account.getId());
        order.verify(sessions).findActiveIdsMostRecentFirst(account.getId());
        order.verify(sessions).revoke(older, account.getId(), NOW);
        order.verify(sessions).revoke(oldest, account.getId(), NOW);
        order.verify(sessions).save(any());
        verify(sessions, never()).revoke(eq(newest), any(), any());
        verify(sessions, never()).revoke(eq(middle), any(), any());
        verify(refreshTokens).revokeAllForSession(older);
        verify(refreshTokens).revokeAllForSession(oldest);
        verify(sessionCache).rememberEnded(older);
        verify(sessionCache).rememberEnded(oldest);
    }

    @Test
    void loginWhenBelowSessionCapShouldEndNoSession() {
        Account account = activeAccount();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubPasswordUnchanged(account);
        when(sessions.findActiveIdsMostRecentFirst(account.getId()))
                .thenReturn(List.of(UUID.randomUUID(), UUID.randomUUID()));
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        verify(accounts).lockById(account.getId());
        verify(sessions, never()).revoke(any(), any(), any());
        verify(refreshTokens, never()).revokeAllForSession(any());
        verifyNoInteractions(sessionCache);
    }

    @Test
    void refreshShouldRotateTokenWithinSameSession() {
        Account account = activeAccount();
        RefreshTokenRecord presented = tokenFor(account.getId(), UUID.randomUUID());
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(sessions.isActive(presented.getSessionId())).thenReturn(true);
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        when(refreshTokens.markReplaced(eq(presented.getId()), any())).thenReturn(1);
        stubTokenIssuer("new");

        TokenPair tokens = successOf(service.refresh(new RefreshCommand("old")));

        assertThat(tokens.refreshToken()).isEqualTo("new");
        ArgumentCaptor<RefreshTokenRecord> saved = ArgumentCaptor.forClass(RefreshTokenRecord.class);
        verify(refreshTokens).save(saved.capture());
        RefreshTokenRecord rotated = saved.getValue();
        verify(refreshTokens).markReplaced(presented.getId(), rotated.getId());
        assertThat(presented.isRevoked()).isTrue();
        assertThat(presented.getReplacedByTokenId()).isEqualTo(rotated.getId());
        assertThat(rotated.getSessionId()).isEqualTo(presented.getSessionId());
        assertThat(rotated.getTokenHash()).isEqualTo("hash-of-new");
        verify(sessions).updateLastUsedAt(presented.getSessionId(), NOW);
        verify(tokenIssuer).issueAccessToken(account, new SessionId(presented.getSessionId()));
    }

    @Test
    void refreshWhenSessionIsLoggedOutShouldFail() {
        RefreshTokenRecord presented = tokenFor(UUID.randomUUID(), UUID.randomUUID());
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(sessions.isActive(presented.getSessionId())).thenReturn(false);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("old")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verify(refreshTokens, never()).markReplaced(any(), any());
        verifyNoInteractions(accounts);
    }

    @Test
    void refreshWhenRaceIsLostShouldTreatAsReuse() {
        Account account = activeAccount();
        RefreshTokenRecord presented = tokenFor(account.getId(), UUID.randomUUID());
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(sessions.isActive(presented.getSessionId())).thenReturn(true);
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        when(tokenIssuer.newRefreshToken()).thenReturn("new");
        when(tokenIssuer.hashRefreshToken("new")).thenReturn("hash-of-new");
        when(tokenIssuer.refreshTokenTtl()).thenReturn(Duration.ofDays(30));
        when(refreshTokens.markReplaced(eq(presented.getId()), any())).thenReturn(0);
        when(sessions.revoke(presented.getSessionId(), account.getId(), NOW)).thenReturn(1);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("old")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.RefreshTokenReuseDetected(new AccountId(account.getId())));
        verify(refreshTokens).revokeAllForSession(presented.getSessionId());
        verify(refreshTokens, never()).save(any());
        verify(tokenIssuer, never()).issueAccessToken(any(), any());
    }

    @Test
    void refreshWhenTokenAlreadyUsedShouldEndWholeSession() {
        AccountId accountId = AccountId.newId();
        RefreshTokenRecord used = RefreshTokenRecord.issue(
                accountId.value(), UUID.randomUUID(), "hash-of-used", NOW, NOW.plus(Duration.ofDays(1)));
        used.revoke();
        when(tokenIssuer.hashRefreshToken("used")).thenReturn("hash-of-used");
        when(refreshTokens.findByTokenHash("hash-of-used")).thenReturn(Optional.of(used));
        when(sessions.revoke(used.getSessionId(), accountId.value(), NOW)).thenReturn(1);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("used")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.RefreshTokenReuseDetected(accountId));
        verify(refreshTokens).revokeAllForSession(used.getSessionId());
        verify(refreshTokens, never()).save(any());
        verify(sessionCache).rememberEnded(used.getSessionId());
    }

    @Test
    void refreshWhenSessionEndedShouldOnlyReturnInvalid() {
        AccountId accountId = AccountId.newId();
        RefreshTokenRecord loggedOut = RefreshTokenRecord.issue(
                accountId.value(), UUID.randomUUID(), "hash-of-logged-out", NOW, NOW.plus(Duration.ofDays(1)));
        loggedOut.revoke();
        when(tokenIssuer.hashRefreshToken("logged-out")).thenReturn("hash-of-logged-out");
        when(refreshTokens.findByTokenHash("hash-of-logged-out")).thenReturn(Optional.of(loggedOut));
        when(sessions.revoke(loggedOut.getSessionId(), accountId.value(), NOW)).thenReturn(0);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("logged-out")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verify(refreshTokens, never()).revokeAllForSession(any());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void refreshWhenTokenExpiredShouldFail() {
        RefreshTokenRecord expiring = RefreshTokenRecord.issue(
                UUID.randomUUID(), UUID.randomUUID(), "hash-of-old", NOW.minus(Duration.ofDays(30)), NOW);
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(expiring));

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("old")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verifyNoInteractions(accounts);
    }

    @Test
    void refreshWhenTokenIsBlankShouldFail() {
        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand(" ")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verifyNoInteractions(tokenIssuer, refreshTokens);
    }

    @Test
    void logoutShouldEndSessionAndItsRefreshTokens() {
        AccountId accountId = AccountId.newId();
        SessionId sessionId = SessionId.newId();
        when(sessions.revoke(sessionId.value(), accountId.value(), NOW)).thenReturn(1);

        service.logout(accountId, sessionId);

        verify(refreshTokens).revokeAllForSession(sessionId.value());
        verify(sessionCache).rememberEnded(sessionId.value());
    }

    @Test
    void logoutWhenSessionNotActiveForAccountShouldChangeNothingElse() {
        AccountId accountId = AccountId.newId();
        SessionId sessionId = SessionId.newId();
        when(sessions.revoke(sessionId.value(), accountId.value(), NOW)).thenReturn(0);

        service.logout(accountId, sessionId);

        verifyNoInteractions(refreshTokens, sessionCache);
    }

    @Test
    void revokeAllSessionsShouldEndEverySessionAndRefreshToken() {
        AccountId accountId = AccountId.newId();
        UUID phone = UUID.randomUUID();
        UUID laptop = UUID.randomUUID();
        when(sessions.revokeAllForAccount(accountId.value(), NOW)).thenReturn(2);
        when(sessions.findIdsRevokedAt(accountId.value(), NOW)).thenReturn(List.of(phone, laptop));

        Result<Integer, AuthenticationFailure> result = service.revokeAllSessions(accountId);

        assertThat(result).isEqualTo(Result.success(2));
        verify(refreshTokens).revokeAllForAccount(accountId.value());
        verify(sessionCache).rememberEnded(phone);
        verify(sessionCache).rememberEnded(laptop);
    }

    @Test
    void isActiveWhenCachedActiveShouldNotAskDatabase() {
        SessionId sessionId = SessionId.newId();
        when(sessionCache.status(sessionId.value())).thenReturn(Status.ACTIVE);

        assertThat(service.isSessionActive(sessionId)).isTrue();
        verifyNoInteractions(sessions);
    }

    @Test
    void isActiveWhenCachedEndedShouldNotAskDatabase() {
        SessionId sessionId = SessionId.newId();
        when(sessionCache.status(sessionId.value())).thenReturn(Status.ENDED);

        assertThat(service.isSessionActive(sessionId)).isFalse();
        verifyNoInteractions(sessions);
    }

    @Test
    void isActiveWhenNotCachedShouldCheckDatabaseAndCache() {
        SessionId sessionId = SessionId.newId();
        when(sessionCache.status(sessionId.value())).thenReturn(Status.UNKNOWN);
        when(sessions.isActive(sessionId.value())).thenReturn(true);

        assertThat(service.isSessionActive(sessionId)).isTrue();
        verify(sessionCache).rememberActive(sessionId.value());
    }

    @Test
    void isActiveWhenEndedInDatabaseShouldCacheAsEnded() {
        SessionId sessionId = SessionId.newId();
        when(sessionCache.status(sessionId.value())).thenReturn(Status.UNKNOWN);
        when(sessions.isActive(sessionId.value())).thenReturn(false);

        assertThat(service.isSessionActive(sessionId)).isFalse();
        verify(sessionCache).rememberEnded(sessionId.value());
        verify(sessionCache, never()).rememberActive(any());
    }

    private static DataIntegrityViolationException constraintViolation(String constraintName) {
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("insert failed", new SQLException("duplicate key", "23505"), constraintName));
    }

    private void stubPasswordUnchanged(Account account) {
        when(accounts.lockAndGetPasswordHash(account.getId())).thenReturn(Optional.of(HASH.encodedValue()));
    }

    private void stubSessionSave() {
        when(sessions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static RefreshTokenRecord tokenFor(UUID accountId, UUID sessionId) {
        return RefreshTokenRecord.issue(accountId, sessionId, "hash-of-old",
                NOW.minusSeconds(60), NOW.plus(Duration.ofDays(1)));
    }

    private void stubTokenIssuer(String rawRefreshToken) {
        when(tokenIssuer.newRefreshToken()).thenReturn(rawRefreshToken);
        when(tokenIssuer.hashRefreshToken(rawRefreshToken)).thenReturn("hash-of-" + rawRefreshToken);
        when(tokenIssuer.refreshTokenTtl()).thenReturn(Duration.ofDays(30));
        when(tokenIssuer.issueAccessToken(any(), any())).thenReturn(new IssuedAccessToken("access", NOW.plusSeconds(900)));
    }

    private static Account activeAccount() {
        return Account.register("binay@example.com", HASH, "Binay", NOW);
    }

    private static TokenPair successOf(Result<TokenPair, AuthenticationFailure> result) {
        TokenPair tokens = result.fold(value -> value, reason -> null);
        assertThat(tokens).as("expected success but got %s", result).isNotNull();
        return tokens;
    }

    private static AuthenticationFailure failureOf(Result<TokenPair, AuthenticationFailure> result) {
        AuthenticationFailure failure = result.fold(value -> null, reason -> reason);
        assertThat(failure).as("expected failure but got %s", result).isNotNull();
        return failure;
    }
}