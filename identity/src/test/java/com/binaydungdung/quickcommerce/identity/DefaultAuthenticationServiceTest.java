package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.event.AccountRegistered;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.repository.AccountRepository;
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
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultAuthenticationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");
    private static final PasswordHash HASH = new PasswordHash("hashed");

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

    @BeforeEach
    void setUp() {
        service = new DefaultAuthenticationService(accounts, refreshTokens, passwordHasher, tokenIssuer, events,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void registerRejectsShortPasswordWithoutTouchingTheRepository() {
        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("asha@example.com", "short", "Asha"));

        assertThat(failureOf(result)).isInstanceOf(AuthenticationFailure.WeakPassword.class);
        verifyNoInteractions(accounts, events);
    }

    @Test
    void registerRejectsEmailThatIsAlreadyTaken() {
        when(accounts.existsByEmail("asha@example.com")).thenReturn(true);

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("Asha@Example.COM", "long-enough", "Asha"));

        assertThat(failureOf(result)).isEqualTo(new AuthenticationFailure.EmailAlreadyRegistered("asha@example.com"));
        verify(accounts, never()).save(any());
    }

    @Test
    void registerSavesAccountPublishesEventAndIssuesTokens() {
        when(accounts.existsByEmail("asha@example.com")).thenReturn(false);
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        stubTokenIssuer("refresh-1");

        Result<TokenPair, AuthenticationFailure> result =
                service.register(new RegisterAccountCommand("Asha@Example.COM", "long-enough", "Asha"));

        TokenPair tokens = successOf(result);
        assertThat(tokens.refreshToken()).isEqualTo("refresh-1");
        assertThat(tokens.refreshTokenExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));

        ArgumentCaptor<Account> saved = ArgumentCaptor.forClass(Account.class);
        verify(accounts).save(saved.capture());
        assertThat(saved.getValue().email()).isEqualTo("asha@example.com");

        ArgumentCaptor<AccountRegistered> event = ArgumentCaptor.forClass(AccountRegistered.class);
        verify(events).publish(event.capture());
        assertThat(event.getValue().accountId()).isEqualTo(saved.getValue().id());
        assertThat(event.getValue().occurredAt()).isEqualTo(NOW);
    }

    @Test
    void loginGivesTheSameAnswerForUnknownEmailAndWrongPassword() {
        Account account = activeAccount();
        when(accounts.findByEmail("ghost@example.com")).thenReturn(Optional.empty());
        when(accounts.findByEmail("asha@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("wrong-password", HASH)).thenReturn(false);

        AuthenticationFailure unknown = failureOf(service.login(new LoginCommand("ghost@example.com", "whatever")));
        AuthenticationFailure wrong = failureOf(service.login(new LoginCommand("asha@example.com", "wrong-password")));

        assertThat(unknown).isEqualTo(new AuthenticationFailure.InvalidCredentials());
        assertThat(wrong).isEqualTo(unknown);
        verifyNoInteractions(refreshTokens);
    }

    @Test
    void loginReportsLockedAccountOnlyAfterPasswordMatches() {
        Account account = activeAccount();
        account.lock();
        when(accounts.findByEmail("asha@example.com")).thenReturn(Optional.of(account));
        when(passwordHasher.matches("long-enough", HASH)).thenReturn(true);

        AuthenticationFailure failure = failureOf(service.login(new LoginCommand("asha@example.com", "long-enough")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.AccountLocked());
    }

    @Test
    void refreshRotatesTokenWithinTheSameFamily() {
        Account account = activeAccount();
        RefreshTokenRecord presented = RefreshTokenRecord.issue(
                account.id(), "hash-of-old", NOW.minusSeconds(60), NOW.plus(Duration.ofDays(1)));
        when(tokenIssuer.hashOpaqueToken("old")).thenReturn("hash-of-old");
        when(refreshTokens.findByTokenHash("hash-of-old")).thenReturn(Optional.of(presented));
        when(accounts.findById(account.id())).thenReturn(Optional.of(account));
        stubTokenIssuer("new");

        TokenPair tokens = successOf(service.refresh(new RefreshCommand("old")));

        assertThat(tokens.refreshToken()).isEqualTo("new");
        ArgumentCaptor<RefreshTokenRecord> saved = ArgumentCaptor.forClass(RefreshTokenRecord.class);
        verify(refreshTokens, times(2)).save(saved.capture());
        List<RefreshTokenRecord> records = saved.getAllValues();
        RefreshTokenRecord rotated = records.get(1);
        assertThat(records.get(0)).isSameAs(presented);
        assertThat(presented.isRevoked()).isTrue();
        assertThat(presented.replacedByTokenId()).isEqualTo(rotated.id());
        assertThat(rotated.familyId()).isEqualTo(presented.familyId());
        assertThat(rotated.tokenHash()).isEqualTo("hash-of-new");
    }

    @Test
    void refreshWithAlreadyUsedTokenRevokesTheWholeFamily() {
        AccountId accountId = AccountId.newId();
        RefreshTokenRecord used = RefreshTokenRecord.issue(accountId, "hash-of-used", NOW, NOW.plus(Duration.ofDays(1)));
        used.revoke();
        when(tokenIssuer.hashOpaqueToken("used")).thenReturn("hash-of-used");
        when(refreshTokens.findByTokenHash("hash-of-used")).thenReturn(Optional.of(used));

        AuthenticationFailure failure = failureOf(service.refresh(new RefreshCommand("used")));

        assertThat(failure).isEqualTo(new AuthenticationFailure.RefreshTokenReuseDetected(accountId));
        verify(refreshTokens).revokeFamily(used.familyId());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void refreshFailsOnceTokenReachesItsExpiry() {
        RefreshTokenRecord expiring = RefreshTokenRecord.issue(
                AccountId.newId(), "hash-of-old", NOW.minus(Duration.ofDays(30)), NOW);
        when(tokenIssuer.hashOpaqueToken("old")).thenReturn("hash-of-old");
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

    private void stubTokenIssuer(String rawRefreshToken) {
        when(tokenIssuer.issueOpaqueRefreshToken()).thenReturn(rawRefreshToken);
        when(tokenIssuer.hashOpaqueToken(rawRefreshToken)).thenReturn("hash-of-" + rawRefreshToken);
        when(tokenIssuer.refreshTokenTtl()).thenReturn(Duration.ofDays(30));
        when(tokenIssuer.issueAccessToken(any())).thenReturn(new IssuedAccessToken("access", NOW.plusSeconds(900)));
    }

    private static Account activeAccount() {
        return Account.register(AccountId.newId(), "asha@example.com", HASH, "Asha", NOW);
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