package com.binaydungdung.quickcommerce.identity.email;

import com.binaydungdung.quickcommerce.identity.email.EmailProperties.Sender;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailPropertiesTest {

    @Test
    void emailsAreLoggedUnlessSmtpIsChosen() {
        EmailProperties properties = new EmailProperties(null, null);

        assertThat(properties.sender()).isEqualTo(Sender.LOG);
        assertThat(properties.from()).isNull();
    }

    @Test
    void theSettingsAreReadFromTheIdentityEmailKeys() {
        EmailProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
                "identity.email.sender", "smtp",
                "identity.email.from", "Quick Commerce <no-reply@binaydungdung.test>",
                "identity.email.outbox.batch-size", "20")))
                .bind("identity.email", EmailProperties.class).get();

        assertThat(properties.sender()).isEqualTo(Sender.SMTP);
        assertThat(properties.fromAddress().getPersonal()).isEqualTo("Quick Commerce");
        assertThat(properties.fromAddress().getAddress()).isEqualTo("no-reply@binaydungdung.test");
    }

    @Test
    void smtpNeedsAFromAddress() {
        assertThatThrownBy(() -> new EmailProperties(Sender.SMTP, null))
                .hasMessage("identity.email.from must be set when identity.email.sender is smtp");
        assertThatThrownBy(() -> new EmailProperties(Sender.SMTP, "  "))
                .hasMessage("identity.email.from must be set when identity.email.sender is smtp");
    }

    @Test
    void aFromAddressThatIsNotValidStopsTheApp() {
        assertThatThrownBy(() -> new EmailProperties(Sender.SMTP, "no-reply"))
                .hasMessage("identity.email.from is not a valid email address");
        assertThatThrownBy(() -> new EmailProperties(Sender.LOG, "no-reply@binaydungdung.test\r\nBcc: binay@example.com"))
                .hasMessage("identity.email.from is not a valid email address");
    }
}