package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.identity.api.*;
import com.binaydungdung.quickcommerce.identity.api.event.AccountRegistered;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.domain.Session;
import com.binaydungdung.quickcommerce.identity.repository.AccountRepository;
import com.binaydungdung.quickcommerce.identity.repository.SessionRepository;
import com.binaydungdung.quickcommerce.identity.security.IssuedAccessToken;
import com.binaydungdung.quickcommerce.identity.security.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.repository.RefreshTokenRepository;
import com.binaydungdung.quickcommerce.identity.security.TokenIssuer;
import com.binaydungdung.quickcommerce.identity.service.DefaultAuthenticationService;
import com.binaydungdung.quickcommerce.shareddomain.event.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    @Mock
    private AccountRepository accounts;
    @Mock
    private RefreshTokenRepository refreshTokens;
    @Mock
    private PasswordHasher passwordHasher;
    @Mock
    private TokenIssuer tokenIssuer;
    @Mock
    private DomainEventPublisher events;

    private DefaultAuthenticationService service;

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");

    @Mock
    private SessionRepository sessions;

    @BeforeEach
    void setUp() {
        when(passwordHasher.hash("unknown-account-placeholder")).thenReturn(UNKNOWN_ACCOUNT_HASH);
        service = new DefaultAuthenticationService(accounts, refreshTokens, sessions, passwordHasher, tokenIssuer, events,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void registerRejectsShortPasswordWithoutTouchingTheRepository() {
        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.com", "short", "Binay", PHONE));

        assertThat(failureOf(result)).isInstanceOf(AuthenticationFailure.WeakPassword.class);
        verifyNoInteractions(accounts, events);
    }

    @Test
    void registerRejectsPasswordLongerThan72Bytes() {
        String password = "é".repeat(37);

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.com", password, "Binay", PHONE));

        assertThat(failureOf(result)).isEqualTo(
                new AuthenticationFailure.WeakPassword("Password must be at most 72 bytes"));
        verifyNoInteractions(accounts, events);
    }

    @Test
    void registerRejectsEmailThatIsAlreadyTaken() {
        when(accounts.existsByEmail("binay@example.com")).thenReturn(true);

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.COM", "long-enough", "Binay", PHONE));

        assertThat(failureOf(result)).isEqualTo(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com"));
        verify(accounts, never()).save(any());
    }

    @Test
    void registerSavesAccountPublishesEventAndIssuesTokens() {
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("binay@example.COM", "long-enough", "Binay", PHONE));

        TokenPair tokens = successOf(result);
        assertThat(tokens.refreshToken()).isEqualTo("refresh-1");
        assertThat(tokens.refreshTokenExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));

        ArgumentCaptor<Account> saved = ArgumentCaptor.forClass(Account.class);
        verify(accounts).save(saved.capture());
        assertThat(saved.getValue().email()).isEqualTo("binay@example.com");

        ArgumentCaptor<AccountRegistered> event = ArgumentCaptor.forClass(AccountRegistered.class);
        verify(events).publish(event.capture());
        assertThat(event.getValue().accountId()).isEqualTo(saved.getValue().id());
        assertThat(event.getValue().occurredAt()).isEqualTo(NOW);
    }

    @Test
    void loginGivesTheSameAnswerForUnknownEmailAndWrongPassword() {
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
    void loginReportsLockedAccountOnlyAfterPasswordMatches() {
        Account account = activeAccount();
        account.lock();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);

        AuthenticationFailure failure = failureOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(failure).isEqualTo(new AuthenticationFailure.AccountLocked());
    }

    @Test
    void loginRehashesAPasswordStoredWithAnOlderCost() {
        Account account = activeAccount();
        PasswordHash stronger = new PasswordHash("stronger-hash");
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        when(passwordHasher.needsRehash(HASH)).thenReturn(true);
        when(passwordHasher.hash("long-enough")).thenReturn(stronger);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(account.passwordHash()).isEqualTo(stronger);
        verify(accounts).save(account);
    }

    @Test
    void loginStartsANewSessionAndTiesBothTokensToIt() {
        Account account = activeAccount();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        ArgumentCaptor<Session> session = ArgumentCaptor.forClass(Session.class);
        verify(sessions).save(session.capture());
        assertThat(session.getValue().accountId()).isEqualTo(account.id());
        assertThat(session.getValue().userAgent()).isEqualTo("QuickCommerce-Android/3.2");
        assertThat(session.getValue().ipAddress()).isEqualTo("203.0.113.7");
        assertThat(session.getValue().createdAt()).isEqualTo(NOW);

        ArgumentCaptor<RefreshTokenRecord> token = ArgumentCaptor.forClass(RefreshTokenRecord.class);
        verify(refreshTokens).save(token.capture());
        assertThat(token.getValue().sessionId()).isEqualTo(session.getValue().id());
        verify(tokenIssuer).issueAccessToken(account, session.getValue().id());
    }

    @Test
    void eachLoginGetsItsOwnSession() {
        Account account = activeAccount();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);
        stubSessionSave();
        stubTokenIssuer("refresh-1");

        service.login(new LoginCommand("binay@example.com", "long-enough", PHONE));
        service.login(new LoginCommand("binay@example.com", "long-enough", ClientInfo.unknown()));

        ArgumentCaptor<Session> saved = ArgumentCaptor.forClass(Session.class);
        verify(sessions, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).id()).isNotEqualTo(saved.getAllValues().get(1).id());
    }

    @Test
    void refreshRotatesTokenWithinTheSameSession() {
        Account account = activeAccount();
        RefreshTokenRecord presented = tokenFor(account.id(), SessionId.newId());
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(sessions.isActive(presented.sessionId())).thenReturn(true);
        when(accounts.findById(account.id())).thenReturn(Optional.of(account));
        when(refreshTokens.markReplaced(eq(presented.id()), any())).thenReturn(true);
        stubTokenIssuer("new");

        TokenPair tokens = successOf(service.refresh(new RefreshCommand("old")));

        assertThat(tokens.refreshToken()).isEqualTo("new");
        ArgumentCaptor<RefreshTokenRecord> saved = ArgumentCaptor.forClass(RefreshTokenRecord.class);
        verify(refreshTokens).save(saved.capture());
        RefreshTokenRecord rotated = saved.getValue();
        verify(refreshTokens).markReplaced(presented.id(), rotated.id());
        assertThat(presented.isRevoked()).isTrue();
        assertThat(presented.replacedByTokenId()).isEqualTo(rotated.id());
        assertThat(rotated.sessionId()).isEqualTo(presented.sessionId());
        assertThat(rotated.tokenHash()).isEqualTo("hash-of-new");
        verify(sessions).updateLastUsedAt(presented.sessionId(), NOW);
        verify(tokenIssuer).issueAccessToken(account, presented.sessionId());
    }

    @Test
    void refreshThatLosesARaceIsTreatedAsReuse() {
        Account account = activeAccount();
        RefreshTokenRecord presented = tokenFor(account.id(), SessionId.newId());
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(sessions.isActive(presented.sessionId())).thenReturn(true);
        when(accounts.findById(account.id())).thenReturn(Optional.of(account));
        when(tokenIssuer.newRefreshToken()).thenReturn("new");
        when(tokenIssuer.hashRefreshToken("new")).thenReturn("hash-of-new");
        when(tokenIssuer.refreshTokenTtl()).thenReturn(Duration.ofDays(30));
        when(refreshTokens.markReplaced(eq(presented.id()), any())).thenReturn(false);
        when(sessions.revoke(presented.sessionId(), account.id(), NOW)).thenReturn(true);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("old")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.RefreshTokenReuseDetected(account.id()));
        verify(refreshTokens).revokeAllForSession(presented.sessionId());
        verify(refreshTokens, never()).save(any());
        verify(tokenIssuer, never()).issueAccessToken(any(), any());
    }

    @Test
    void refreshFailsAfterTheSessionIsLoggedOut() {
        RefreshTokenRecord presented = tokenFor(AccountId.newId(), SessionId.newId());
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(sessions.isActive(presented.sessionId())).thenReturn(false);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("old")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verify(refreshTokens, never()).markReplaced(any(), any());
        verifyNoInteractions(accounts);
    }

    @Test
    void refreshFailsOnceTokenReachesItsExpiry() {
        RefreshTokenRecord expiring = RefreshTokenRecord.issue(
                AccountId.newId(), SessionId.newId(), "hash-of-old", NOW.minus(Duration.ofDays(30)), NOW);
        when(tokenIssuer.hashRefreshToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(expiring));

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("old")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verifyNoInteractions(accounts);
    }

    @Test
    void refreshRejectsBlankToken() {
        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand(" ")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        verifyNoInteractions(tokenIssuer, refreshTokens);
    }

    @Test
    void logoutEndsTheSessionAndItsRefreshTokens() {
        AccountId accountId = AccountId.newId();
        SessionId sessionId = SessionId.newId();
        when(sessions.revoke(sessionId, accountId, NOW)).thenReturn(true);

        service.logout(accountId, sessionId);

        verify(refreshTokens).revokeAllForSession(sessionId);
    }

    @Test
    void logoutOfASessionThatIsNotActiveForTheAccountChangesNothingElse() {
        AccountId accountId = AccountId.newId();
        SessionId sessionId = SessionId.newId();
        when(sessions.revoke(sessionId, accountId, NOW)).thenReturn(false);

        service.logout(accountId, sessionId);

        verifyNoInteractions(refreshTokens);
    }

    @Test
    void revokeAllSessionsEndsEverySessionAndRefreshToken() {
        AccountId accountId = AccountId.newId();
        when(sessions.revokeAllForAccount(accountId, NOW)).thenReturn(3);

        Result<Integer, AuthenticationFailure> result = service.revokeAllSessions(accountId);

        assertThat(result).isEqualTo(Result.success(3));
        verify(refreshTokens).revokeAllForAccount(accountId);
    }

    @Test
    void sessionIsActiveAsLongAsTheRepositorySaysSo() {
        SessionId sessionId = SessionId.newId();
        when(sessions.isActive(sessionId)).thenReturn(true);

        assertThat(service.isSessionActive(sessionId)).isTrue();
    }

    @Test
    void refreshWithAlreadyUsedTokenEndsTheWholeSession() {
        AccountId accountId = AccountId.newId();
        RefreshTokenRecord used = RefreshTokenRecord.issue(
                accountId, SessionId.newId(), "hash-of-used", NOW, NOW.plus(Duration.ofDays(1)));
        used.revoke();
        when(tokenIssuer.hashRefreshToken("used")).thenReturn("hash-of-used");
        when(refreshTokens.findByTokenHash("hash-of-used")).thenReturn(Optional.of(used));
        when(sessions.revoke(used.sessionId(), accountId, NOW)).thenReturn(true);

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("used")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.RefreshTokenReuseDetected(accountId));
        verify(refreshTokens).revokeAllForSession(used.sessionId());
        verify(refreshTokens, never()).save(any());
    }

    private void stubTokenIssuer(String rawRefreshToken) {
        when(tokenIssuer.newRefreshToken()).thenReturn(rawRefreshToken);
        when(tokenIssuer.hashRefreshToken(rawRefreshToken)).thenReturn("hash-of-" + rawRefreshToken);
        when(tokenIssuer.refreshTokenTtl()).thenReturn(Duration.ofDays(30));
        when(tokenIssuer.issueAccessToken(any(), any())).thenReturn(new IssuedAccessToken("access", NOW.plusSeconds(900)));
    }

    private void stubSessionSave() {
        when(sessions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static RefreshTokenRecord tokenFor(AccountId accountId, SessionId sessionId) {
        return RefreshTokenRecord.issue(accountId, sessionId, "hash-of-old",
                NOW.minusSeconds(60), NOW.plus(Duration.ofDays(1)));
    }

    private static Account activeAccount() {
        return Account.register(AccountId.newId(), "binay@example.com", HASH, "Binay", NOW);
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