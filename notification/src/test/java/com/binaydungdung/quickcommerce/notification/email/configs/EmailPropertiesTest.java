package com.binaydungdung.quickcommerce.notification.email.configs;

import com.binaydungdung.quickcommerce.notification.email.configs.EmailProperties.Sender;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailPropertiesTest {

    @Test
    void createWhenSmtpNotChosenShouldLogEmails() {
        EmailProperties properties = new EmailProperties(null, null);

        assertThat(properties.sender()).isEqualTo(Sender.LOG);
        assertThat(properties.from()).isNull();
    }

    @Test
    void bindShouldReadNotificationEmailKeys() {
        EmailProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
                "notification.email.sender", "smtp",
                "notification.email.from", "Quick Commerce <no-reply@binaydungdung.test>",
                "notification.email.outbox.batch-size", "20")))
                .bind("notification.email", EmailProperties.class).get();

        assertThat(properties.sender()).isEqualTo(Sender.SMTP);
        assertThat(properties.fromAddress().getPersonal()).isEqualTo("Quick Commerce");
        assertThat(properties.fromAddress().getAddress()).isEqualTo("no-reply@binaydungdung.test");
    }

    @Test
    void createWhenSmtpWithoutFromAddressShouldThrowException() {
        assertThatThrownBy(() -> new EmailProperties(Sender.SMTP, null))
                .hasMessage("notification.email.from must be set when notification.email.sender is smtp");
        assertThatThrownBy(() -> new EmailProperties(Sender.SMTP, "  "))
                .hasMessage("notification.email.from must be set when notification.email.sender is smtp");
    }

    @Test
    void createWhenFromAddressIsInvalidShouldThrowException() {
        assertThatThrownBy(() -> new EmailProperties(Sender.SMTP, "no-reply"))
                .hasMessage("notification.email.from is not a valid email address");
        assertThatThrownBy(() -> new EmailProperties(Sender.LOG, "no-reply@binaydungdung.test\r\nBcc: binay@example.com"))
                .hasMessage("notification.email.from is not a valid email address");
    }
}