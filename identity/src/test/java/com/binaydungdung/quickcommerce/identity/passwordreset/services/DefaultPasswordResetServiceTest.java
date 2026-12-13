package com.binaydungdung.quickcommerce.identity.passwordreset.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.RequestPasswordResetCommand;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.ResetPasswordCommand;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.password.services.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.passwordreset.configs.PasswordResetProperties;
import com.binaydungdung.quickcommerce.identity.passwordreset.models.PasswordReset;
import com.binaydungdung.quickcommerce.identity.passwordreset.repositories.PasswordResetRepository;
import com.binaydungdung.quickcommerce.identity.token.services.RandomTokens;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultPasswordResetServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final URI LINK_URL = URI.create("https://app.binaydungdung.test/password-reset");
    private static final Pattern TOKEN_IN_LINK =
            Pattern.compile(Pattern.quote(LINK_URL + "#token=") + "([A-Za-z0-9_-]+)");
    private static final PasswordHash OLD_HASH = new PasswordHash("$2a$10$hash-of-old-password");
    private static final PasswordHash NEW_HASH = new PasswordHash("$2a$10$hash-of-new-password");

    @Mock
    private AccountRepository accounts;
    @Mock
    private PasswordResetRepository passwordResets;
    @Mock
    private AuthenticationService authenticationService;
    @Mock
    private PasswordHasher passwordHasher;
    @Mock
    private EmailOutbox emailOutbox;
    @Mock
    private DomainEventPublisher events;

    private DefaultPasswordResetService service;
    private Account account;

    @BeforeEach
    void setUp() {
        service = new DefaultPasswordResetService(accounts, passwordResets, authenticationService, passwordHasher,
                emailOutbox, events, Clock.fixed(NOW, ZoneOffset.UTC),
                new PasswordResetProperties(LINK_URL, Duration.ofMinutes(30), null));
        account = Account.register("binay@example.com", OLD_HASH, "Binay", NOW.minus(Duration.ofDays(30)));
    }

    @Test
    void requestPasswordResetShouldEmailLinkAndStoreOnlyTokenHash() {
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));

        service.requestPasswordReset(new RequestPasswordResetCommand(" Binay@Example.COM "));

        EmailMessage email = sentEmail();
        assertThat(email.to()).isEqualTo("binay@example.com");
        assertThat(email.subject()).isEqualTo("Reset your Quick Commerce password");
        assertThat(email.body()).contains("expires in 30 minutes");
        String rawToken = tokenIn(email);

        ArgumentCaptor<PasswordReset> saved = ArgumentCaptor.forClass(PasswordReset.class);
        verify(passwordResets).saveReplacingUnused(saved.capture());
        assertThat(saved.getValue().getAccountId()).isEqualTo(account.getId());
        assertThat(saved.getValue().getTokenHash()).isEqualTo(RandomTokens.hash(rawToken)).isNotEqualTo(rawToken);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
    }

    @Test
    void requestPasswordResetWhenNoAccountShouldEmailNoteAndStoreNothing() {
        when(accounts.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        service.requestPasswordReset(new RequestPasswordResetCommand("ghost@example.com"));

        EmailMessage email = sentEmail();
        assertThat(email.to()).isEqualTo("ghost@example.com");
        assertThat(email.body()).contains("There is no account with this email").doesNotContain("#token=");
        verifyNoInteractions(passwordResets);
    }

    @Test
    void requestPasswordResetWhenAccountIsLockedShouldEmailNoteAndStoreNothing() {
        account.lock();
        when(accounts.findByEmail("binay@example.com")).thenReturn(Optional.of(account));

        service.requestPasswordReset(new RequestPasswordResetCommand("binay@example.com"));

        assertThat(sentEmail().body()).contains("The account is locked").doesNotContain("#token=");
        verifyNoInteractions(passwordResets);
    }

    @Test
    void resetPasswordWhenPasswordIsWeakShouldRefuseBeforeUsingLink() {
        Result<Void, AuthenticationFailure> result = service.resetPassword(new ResetPasswordCommand("token", "short"));

        assertThat(failureOf(result)).isEqualTo(
                new AuthenticationFailure.WeakPassword("Password must be at least 8 characters"));
        verifyNoInteractions(passwordResets, accounts, authenticationService, emailOutbox);
    }

    @Test
    void resetPasswordWhenTokenIsBlankOrUnknownShouldReturnInvalidLink() {
        when(passwordResets.findByTokenHash(RandomTokens.hash("made-up"))).thenReturn(Optional.empty());

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand(" ", "new-long-enough"))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand("made-up", "new-long-enough"))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        verifyNoInteractions(accounts, authenticationService, emailOutbox);
    }

    @Test
    void resetPasswordWhenLinkUsedOrExpiredShouldChangeNothing() {
        PasswordReset reset = storedReset("used-token");
        when(passwordResets.markUsed(reset.getId(), NOW)).thenReturn(0);

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand("used-token", "new-long-enough"))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        verifyNoInteractions(accounts, authenticationService, emailOutbox);
    }

    @Test
    void resetPasswordShouldUseLinkSetPasswordUnderLockAndEndSessions() {
        PasswordReset reset = storedReset("good-token");
        when(passwordResets.markUsed(reset.getId(), NOW)).thenReturn(1);
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        when(passwordHasher.hash("new-long-enough")).thenReturn(NEW_HASH);

        Result<Void, AuthenticationFailure> result =
                service.resetPassword(new ResetPasswordCommand("good-token", "new-long-enough"));

        assertThat(result.isSuccess()).isTrue();
        assertThat(account.getPasswordHash()).isEqualTo(NEW_HASH);
        InOrder order = inOrder(passwordResets, accounts, authenticationService);
        order.verify(passwordResets).markUsed(reset.getId(), NOW);
        order.verify(accounts).lockById(account.getId());
        order.verify(accounts).findById(account.getId());
        order.verify(accounts).save(account);
        order.verify(authenticationService).revokeAllSessions(new AccountId(account.getId()));
        EmailMessage email = sentEmail();
        assertThat(email.to()).isEqualTo("binay@example.com");
        assertThat(email.subject()).isEqualTo("Your Quick Commerce password was changed");
    }

    @Test
    void resetPasswordWhenAccountLockedAfterLinkShouldKeepPassword() {
        PasswordReset reset = storedReset("good-token");
        account.lock();
        when(passwordResets.markUsed(reset.getId(), NOW)).thenReturn(1);
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand("good-token", "new-long-enough"))))
                .isEqualTo(new AuthenticationFailure.AccountLocked());
        assertThat(account.getPasswordHash()).isEqualTo(OLD_HASH);
        verify(accounts, never()).save(any());
        verifyNoInteractions(authenticationService, emailOutbox);
    }

    private PasswordReset storedReset(String rawToken) {
        PasswordReset reset = PasswordReset.create(account.getId(), RandomTokens.hash(rawToken),
                NOW.minus(Duration.ofMinutes(5)), NOW.plus(Duration.ofMinutes(25)));
        when(passwordResets.findByTokenHash(RandomTokens.hash(rawToken))).thenReturn(Optional.of(reset));
        return reset;
    }

    private EmailMessage sentEmail() {
        ArgumentCaptor<EmailMessage> sent = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emailOutbox).add(sent.capture());
        return sent.getValue();
    }

    private static String tokenIn(EmailMessage email) {
        Matcher matcher = TOKEN_IN_LINK.matcher(email.body());
        assertThat(matcher.find()).as("link in %s", email.body()).isTrue();
        return matcher.group(1);
    }

    private static AuthenticationFailure failureOf(Result<Void, AuthenticationFailure> result) {
        AuthenticationFailure failure = result.fold(value -> null, reason -> reason);
        assertThat(failure).as("expected failure but got %s", result).isNotNull();
        return failure;
    }
}