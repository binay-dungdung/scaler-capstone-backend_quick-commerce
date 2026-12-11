package com.binaydungdung.quickcommerce.identity.config;

import com.binaydungdung.quickcommerce.identity.email.EmailProperties;
import com.binaydungdung.quickcommerce.identity.email.EmailProperties.Sender;
import com.binaydungdung.quickcommerce.identity.email.LoggingEmailSender;
import com.binaydungdung.quickcommerce.identity.email.SmtpEmailSender;
import com.binaydungdung.quickcommerce.identity.sms.LoggingSmsSender;
import com.binaydungdung.quickcommerce.identity.sms.SmsProperties;
import com.binaydungdung.quickcommerce.identity.sms.TwilioSmsSender;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityConfigurationTest {

    private static final String FROM = "Quick Commerce <no-reply@binaydungdung.test>";
    private static final Clock CLOCK = Clock.systemUTC();

    @Test
    void rolesClaimBecomesRoleAuthoritiesAndTheCallerIsTheAccount() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("6f1c2d3e-0000-4000-8000-000000000001")
                .claim("roles", List.of("CUSTOMER", "PLATFORM_ADMIN"))
                .build();

        AbstractAuthenticationToken authentication =
                new IdentityConfiguration().accessTokenAuthenticationConverter().convert(jwt);

        assertThat(authentication.getName()).isEqualTo("6f1c2d3e-0000-4000-8000-000000000001");
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_CUSTOMER", "ROLE_PLATFORM_ADMIN");
    }

    @Test
    void emailsAreLoggedByDefault() {
        assertThat(new IdentityConfiguration().emailSender(new EmailProperties(null, null), Optional.empty(), CLOCK))
                .isInstanceOf(LoggingEmailSender.class);
    }

    @Test
    void smtpSendsThroughTheMailSenderSpringBootBuilt() {
        assertThat(new IdentityConfiguration().emailSender(new EmailProperties(Sender.SMTP, FROM),
                Optional.of(mailSender("smtp.binaydungdung.test")), CLOCK))
                .isInstanceOf(SmtpEmailSender.class);
    }

    @Test
    void smtpWithoutAMailHostStopsTheApp() {
        IdentityConfiguration configuration = new IdentityConfiguration();
        EmailProperties smtp = new EmailProperties(Sender.SMTP, FROM);

        assertThatThrownBy(() -> configuration.emailSender(smtp, Optional.empty(), CLOCK))
                .hasMessage("identity.email.sender is smtp, so spring.mail.host must be set");
        assertThatThrownBy(() -> configuration.emailSender(smtp, Optional.of(mailSender("")), CLOCK))
                .hasMessage("identity.email.sender is smtp, so spring.mail.host must be set");
    }

    @Test
    void smsAreLoggedByDefault() {
        assertThat(new IdentityConfiguration().smsSender(new SmsProperties(null, null, null, null),
                RestClient.builder())).isInstanceOf(LoggingSmsSender.class);
    }

    @Test
    void twilioSendsWhenItIsPickedAndSetUp() {
        SmsProperties twilio = new SmsProperties(SmsProperties.Sender.TWILIO, null, null,
                new SmsProperties.Twilio(null, "AC" + "0123456789abcdef".repeat(2), "auth-token", null,
                        "+15005550006", null, null));

        assertThat(new IdentityConfiguration().smsSender(twilio, RestClient.builder()))
                .isInstanceOf(TwilioSmsSender.class);
    }

    private static JavaMailSenderImpl mailSender(String host) {
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(host);
        return mailSender;
    }
}