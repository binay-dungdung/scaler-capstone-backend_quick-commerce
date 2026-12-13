package com.binaydungdung.quickcommerce.notification.sms.configs;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SmsPropertiesTest {

    public static final String ACCOUNT_SID = "AC" + "0123456789abcdef".repeat(2);
    public static final String MESSAGING_SERVICE_SID = "MG" + "fedcba9876543210".repeat(2);

    @Test
    void createWhenUnsetShouldLogSms() {
        SmsProperties properties = new SmsProperties(null, null, null, null);

        assertThat(properties.sender()).isEqualTo(SmsProperties.Sender.LOG);
        assertThat(properties.threads()).isEqualTo(4);
        assertThat(properties.queueSize()).isEqualTo(500);
        assertThat(properties.twilio().baseUrl()).isEqualTo(URI.create("https://api.twilio.com"));
        assertThat(properties.twilio().connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.twilio().readTimeout()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void createWhenTwilioHasMessagingServiceOrFromNumberShouldSucceed() {
        new SmsProperties(SmsProperties.Sender.TWILIO, null, null,
                twilio(ACCOUNT_SID, "auth-token", MESSAGING_SERVICE_SID, null));
        new SmsProperties(SmsProperties.Sender.TWILIO, null, null,
                twilio(ACCOUNT_SID, "auth-token", null, "+15005550006"));
    }

    @Test
    void createWhenTwilioSettingsMissingShouldThrowException() {
        assertThatThrownBy(() -> twilioSender(twilio(null, "auth-token", MESSAGING_SERVICE_SID, null)))
                .hasMessage("notification.sms.twilio.account-sid must be set to the account SID (AC and 32 hex digits)");
        assertThatThrownBy(() -> twilioSender(twilio("AC123", "auth-token", MESSAGING_SERVICE_SID, null)))
                .hasMessage("notification.sms.twilio.account-sid must be set to the account SID (AC and 32 hex digits)");
        assertThatThrownBy(() -> twilioSender(twilio(ACCOUNT_SID, " ", MESSAGING_SERVICE_SID, null)))
                .hasMessage("notification.sms.twilio.auth-token must be set");
        assertThatThrownBy(() -> twilioSender(twilio(ACCOUNT_SID, "auth-token", null, null)))
                .hasMessage("notification.sms.twilio needs messaging-service-sid or from-number");
        assertThatThrownBy(() -> twilioSender(twilio(ACCOUNT_SID, "auth-token", "MG123", null)))
                .hasMessage("notification.sms.twilio.messaging-service-sid must be MG and 32 hex digits");
        assertThatThrownBy(() -> twilioSender(twilio(ACCOUNT_SID, "auth-token", null, "5005550006")))
                .hasMessage("notification.sms.twilio.from-number must be in E.164 form, such as +15005550006");
    }

    @Test
    void toStringShouldHideAuthToken() {
        assertThat(twilio(ACCOUNT_SID, "secret-auth-token", MESSAGING_SERVICE_SID, null).toString())
                .doesNotContain("secret-auth-token");
    }

    @Test
    void createWhenThreadsOrQueueSizeNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> new SmsProperties(null, 0, null, null))
                .hasMessage("notification.sms.threads must be between 1 and 64");
        assertThatThrownBy(() -> new SmsProperties(null, null, 0, null))
                .hasMessage("notification.sms.queue-size must be at least 1");
    }

    static SmsProperties.Twilio twilio(String accountSid, String authToken, String messagingServiceSid,
                                       String fromNumber) {
        return new SmsProperties.Twilio(null, accountSid, authToken, messagingServiceSid, fromNumber, null, null);
    }

    private static SmsProperties twilioSender(SmsProperties.Twilio twilio) {
        return new SmsProperties(SmsProperties.Sender.TWILIO, null, null, twilio);
    }
}
