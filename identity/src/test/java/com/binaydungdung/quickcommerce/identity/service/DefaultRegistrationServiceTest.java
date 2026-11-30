package com.binaydungdung.quickcommerce.identity.service;

import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.ConfirmRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.api.StartRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.PendingRegistration;
import com.binaydungdung.quickcommerce.identity.email.EmailMessage;
import com.binaydungdung.quickcommerce.identity.email.EmailSender;
import com.binaydungdung.quickcommerce.identity.registration.RegistrationProperties;
import com.binaydungdung.quickcommerce.identity.repository.AccountRepository;
import com.binaydungdung.quickcommerce.identity.repository.PendingRegistrationRepository;
import com.binaydungdung.quickcommerce.identity.security.PasswordHasher;
import com.binaydungdung.quickcommerce.identity.security.RandomTokens;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultRegistrationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final URI LINK_URL = URI.create("https://app.binaydungdung.test/register/confirm");
    private static final Pattern TOKEN_IN_LINK =
            Pattern.compile(Pattern.quote(LINK_URL + "#token=") + "([A-Za-z0-9_-]+)");
    private static final PasswordHash HASH = new PasswordHash("$2a$10$hash-of-long-enough");
    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final TokenPair TOKENS = new TokenPair("access", NOW.plusSeconds(900), "refresh",
            NOW.plus(Duration.ofDays(30)));

    @Mock
    private AccountRepository accounts;
    @Mock
    private PendingRegistrationRepository pendingRegistrations;
    @Mock
    private DefaultAuthenticationService authenticationService;
    @Mock
    private PasswordHasher passwordHasher;
    @Mock
    private EmailSender emailSender;

    private DefaultRegistrationService service;

    @BeforeEach
    void setUp() {
        service = service(Duration.ofHours(24));
    }

    @Test
    void aNewEmailIsStoredAsPendingAndGetsALinkWhoseTokenIsStoredOnlyAsAHash() {
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);

        Result<Void, AuthenticationFailure> result =
                service.startRegistration(new StartRegistrationCommand(" Binay@Example.COM ", "long-enough", "Binay"));

        assertThat(result.isSuccess()).isTrue();
        EmailMessage email = sentEmail();
        assertThat(email.to()).isEqualTo("binay@example.com");
        assertThat(email.subject()).isEqualTo("Confirm your email for Quick Commerce");
        assertThat(email.body()).contains("expires in 24 hours");
        String rawToken = tokenIn(email);

        ArgumentCaptor<PendingRegistration> saved = ArgumentCaptor.forClass(PendingRegistration.class);
        verify(pendingRegistrations).saveReplacingUnconfirmed(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("binay@example.com");
        assertThat(saved.getValue().getPasswordHash()).isEqualTo(HASH);
        assertThat(saved.getValue().getDisplayName()).isEqualTo("Binay");
        assertThat(saved.getValue().getTokenHash()).isEqualTo(RandomTokens.hash(rawToken)).isNotEqualTo(rawToken);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        verifyNoInteractions(authenticationService);
    }

    @Test
    void eachRequestGetsItsOwnToken() {
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);

        service.startRegistration(new StartRegistrationCommand("binay@example.com", "long-enough", "Binay"));
        service.startRegistration(new StartRegistrationCommand("binay@example.com", "long-enough", "Binay"));

        ArgumentCaptor<EmailMessage> sent = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emailSender, times(2)).send(sent.capture());
        assertThat(tokenIn(sent.getAllValues().get(0))).isNotEqualTo(tokenIn(sent.getAllValues().get(1)));
    }

    @Test
    void aRegisteredEmailGetsANoteInsteadOfALinkAndThePasswordIsStillHashed() {
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        when(accounts.existsByEmail("binay@example.com")).thenReturn(true);

        Result<Void, AuthenticationFailure> result =
                service.startRegistration(new StartRegistrationCommand("binay@example.com", "long-enough", "Binay"));

        assertThat(result.isSuccess()).isTrue();
        EmailMessage email = sentEmail();
        assertThat(email.to()).isEqualTo("binay@example.com");
        assertThat(email.subject()).isEqualTo("You already have a Quick Commerce account");
        assertThat(email.body()).doesNotContain("#token=");
        verify(passwordHasher).hash("long-enough");
        verify(pendingRegistrations, never()).saveReplacingUnconfirmed(any());
    }

    @Test
    void aWeakPasswordIsRejectedBeforeTheEmailIsLookedUp() {
        Result<Void, AuthenticationFailure> result =
                service.startRegistration(new StartRegistrationCommand("binay@example.com", "short", "Binay"));

        assertThat(result).isEqualTo(Result.failure(
                new AuthenticationFailure.WeakPassword("Password must be at least 8 characters")));
        verifyNoInteractions(accounts, pendingRegistrations, passwordHasher, emailSender);
    }

    @Test
    void aFailedSendIsNotPassedOnToTheCaller() {
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);
        doThrow(new IllegalStateException("mail server down")).when(emailSender).send(any());

        Result<Void, AuthenticationFailure> result =
                service.startRegistration(new StartRegistrationCommand("binay@example.com", "long-enough", "Binay"));

        assertThat(result.isSuccess()).isTrue();
        verify(pendingRegistrations).saveReplacingUnconfirmed(any());
    }

    @Test
    void aShortLinkLifetimeIsDescribedInMinutes() {
        service = service(Duration.ofMinutes(90));
        when(passwordHasher.hash("long-enough")).thenReturn(HASH);
        when(accounts.existsByEmail("binay@example.com")).thenReturn(false);

        service.startRegistration(new StartRegistrationCommand("binay@example.com", "long-enough", "Binay"));

        assertThat(sentEmail().body()).contains("expires in 90 minutes");
    }

    @Test
    void aValidLinkCreatesTheAccountWithWhatWasTypedAtRegister() {
        PendingRegistration registration = pendingFor("raw-token");
        when(pendingRegistrations.findByTokenHash(RandomTokens.hash("raw-token")))
                .thenReturn(Optional.of(registration));
        when(pendingRegistrations.markConfirmed(registration.getId(), NOW)).thenReturn(1);
        when(authenticationService.registerWithPasswordHash("binay@example.com", HASH, "Binay", PHONE))
                .thenReturn(Result.success(TOKENS));

        Result<TokenPair, AuthenticationFailure> result =
                service.confirmRegistration(new ConfirmRegistrationCommand("raw-token", PHONE));

        assertThat(result).isEqualTo(Result.success(TOKENS));
        verifyNoInteractions(passwordHasher);
    }

    @Test
    void anUnknownTokenIsAnInvalidLink() {
        when(pendingRegistrations.findByTokenHash(RandomTokens.hash("made-up"))).thenReturn(Optional.empty());

        Result<TokenPair, AuthenticationFailure> result =
                service.confirmRegistration(new ConfirmRegistrationCommand("made-up", PHONE));

        assertThat(result).isEqualTo(Result.failure(new AuthenticationFailure.InvalidOrExpiredRegistrationLink()));
        verifyNoInteractions(authenticationService);
    }

    @Test
    void aLinkThatIsUsedReplacedOrExpiredIsAnInvalidLink() {
        PendingRegistration registration = pendingFor("raw-token");
        when(pendingRegistrations.findByTokenHash(RandomTokens.hash("raw-token")))
                .thenReturn(Optional.of(registration));
        when(pendingRegistrations.markConfirmed(registration.getId(), NOW)).thenReturn(0);

        Result<TokenPair, AuthenticationFailure> result =
                service.confirmRegistration(new ConfirmRegistrationCommand("raw-token", PHONE));

        assertThat(result).isEqualTo(Result.failure(new AuthenticationFailure.InvalidOrExpiredRegistrationLink()));
        verifyNoInteractions(authenticationService);
    }

    @Test
    void aBlankTokenIsAnInvalidLinkWithoutALookup() {
        Result<TokenPair, AuthenticationFailure> result =
                service.confirmRegistration(new ConfirmRegistrationCommand(" ", PHONE));

        assertThat(result).isEqualTo(Result.failure(new AuthenticationFailure.InvalidOrExpiredRegistrationLink()));
        verifyNoInteractions(pendingRegistrations, authenticationService);
    }

    @Test
    void anEmailThatGotAnAccountMeanwhileIsPassedOn() {
        PendingRegistration registration = pendingFor("raw-token");
        AuthenticationFailure taken = new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com");
        when(pendingRegistrations.findByTokenHash(RandomTokens.hash("raw-token")))
                .thenReturn(Optional.of(registration));
        when(pendingRegistrations.markConfirmed(registration.getId(), NOW)).thenReturn(1);
        when(authenticationService.registerWithPasswordHash(any(), any(), any(), any()))
                .thenReturn(Result.failure(taken));

        Result<TokenPair, AuthenticationFailure> result =
                service.confirmRegistration(new ConfirmRegistrationCommand("raw-token", PHONE));

        assertThat(result).isEqualTo(Result.failure(taken));
    }

    private DefaultRegistrationService service(Duration linkValidFor) {
        return new DefaultRegistrationService(accounts, pendingRegistrations, authenticationService, passwordHasher,
                emailSender, Clock.fixed(NOW, ZoneOffset.UTC),
                new RegistrationProperties(LINK_URL, linkValidFor, null));
    }

    private EmailMessage sentEmail() {
        ArgumentCaptor<EmailMessage> sent = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emailSender).send(sent.capture());
        return sent.getValue();
    }

    private static String tokenIn(EmailMessage email) {
        Matcher matcher = TOKEN_IN_LINK.matcher(email.body());
        assertThat(matcher.find()).as("link in %s", email.body()).isTrue();
        return matcher.group(1);
    }

    private static PendingRegistration pendingFor(String rawToken) {
        return PendingRegistration.create("binay@example.com", HASH, "Binay", RandomTokens.hash(rawToken),
                NOW.minusSeconds(60), NOW.plus(Duration.ofHours(24)));
    }
}