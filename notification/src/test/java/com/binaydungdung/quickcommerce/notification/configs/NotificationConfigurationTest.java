package com.binaydungdung.quickcommerce.notification.configs;

import com.binaydungdung.quickcommerce.notification.email.configs.EmailProperties;
import com.binaydungdung.quickcommerce.notification.email.configs.EmailProperties.Sender;
import com.binaydungdung.quickcommerce.notification.email.services.LoggingEmailSender;
import com.binaydungdung.quickcommerce.notification.email.services.SmtpEmailSender;
import com.binaydungdung.quickcommerce.notification.sms.configs.SmsProperties;
import com.binaydungdung.quickcommerce.notification.sms.services.LoggingSmsSender;
import com.binaydungdung.quickcommerce.notification.sms.services.TwilioSmsSender;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationConfigurationTest {

    private static final String FROM = "Quick Commerce <no-reply@binaydungdung.test>";
    private static final Clock CLOCK = Clock.systemUTC();

    @Test
    void emailSenderWhenUnsetShouldLogEmails() {
        assertThat(new NotificationConfiguration().emailSender(new EmailProperties(null, null), Optional.empty(), CLOCK))
                .isInstanceOf(LoggingEmailSender.class);
    }

    @Test
    void emailSenderWhenSmtpShouldUseSpringBootMailSender() {
        assertThat(new NotificationConfiguration().emailSender(new EmailProperties(Sender.SMTP, FROM),
                Optional.of(mailSender("smtp.binaydungdung.test")), CLOCK))
                .isInstanceOf(SmtpEmailSender.class);
    }

    @Test
    void emailSenderWhenSmtpWithoutMailHostShouldThrowException() {
        NotificationConfiguration configuration = new NotificationConfiguration();
        EmailProperties smtp = new EmailProperties(Sender.SMTP, FROM);

        assertThatThrownBy(() -> configuration.emailSender(smtp, Optional.empty(), CLOCK))
                .hasMessage("notification.email.sender is smtp, so spring.mail.host must be set");
        assertThatThrownBy(() -> configuration.emailSender(smtp, Optional.of(mailSender("")), CLOCK))
                .hasMessage("notification.email.sender is smtp, so spring.mail.host must be set");
    }

    @Test
    void smsSenderWhenUnsetShouldLogSms() {
        assertThat(new NotificationConfiguration().smsSender(new SmsProperties(null, null, null, null),
                RestClient.builder())).isInstanceOf(LoggingSmsSender.class);
    }

    @Test
    void smsSenderWhenTwilioIsSetUpShouldUseTwilio() {
        SmsProperties twilio = new SmsProperties(SmsProperties.Sender.TWILIO, null, null,
                new SmsProperties.Twilio(null, "AC" + "0123456789abcdef".repeat(2), "auth-token", null,
                        "+15005550006", null, null));

        assertThat(new NotificationConfiguration().smsSender(twilio, RestClient.builder()))
                .isInstanceOf(TwilioSmsSender.class);
    }

    private static JavaMailSenderImpl mailSender(String host) {
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(host);
        return mailSender;
    }
}