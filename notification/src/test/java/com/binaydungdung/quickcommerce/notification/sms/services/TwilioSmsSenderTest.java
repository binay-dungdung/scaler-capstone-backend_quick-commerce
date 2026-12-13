package com.binaydungdung.quickcommerce.notification.sms.services;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.sms.configs.SmsProperties;
import com.binaydungdung.quickcommerce.notification.sms.exceptions.SmsRejectedException;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static com.binaydungdung.quickcommerce.notification.sms.configs.SmsPropertiesTest.ACCOUNT_SID;
import static com.binaydungdung.quickcommerce.notification.sms.configs.SmsPropertiesTest.MESSAGING_SERVICE_SID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TwilioSmsSenderTest {

    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");
    private static final SmsMessage MESSAGE = new SmsMessage(NUMBER, "041977 is your Quick Commerce login code.");

    private FakeTwilio twilio;

    @BeforeEach
    void startTwilio() throws IOException {
        twilio = new FakeTwilio();
    }

    @AfterEach
    void stopTwilio() {
        twilio.close();
    }

    @Test
    void anSmsIsPostedAsAFormToTheAccountsMessagesWithBasicAuth() {
        sender(MESSAGING_SERVICE_SID, null, Duration.ofSeconds(10)).send(MESSAGE);

        FakeTwilio.Request request = twilio.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/2010-04-01/Accounts/" + ACCOUNT_SID + "/Messages.json");
        assertThat(request.contentType()).startsWith("application/x-www-form-urlencoded");
        assertThat(request.authorization()).isEqualTo("Basic " + Base64.getEncoder()
                .encodeToString((ACCOUNT_SID + ":auth-token").getBytes(StandardCharsets.UTF_8)));
        assertThat(request.form()).containsEntry("To", "+919876543210")
                .containsEntry("Body", MESSAGE.body())
                .containsEntry("MessagingServiceSid", MESSAGING_SERVICE_SID)
                .doesNotContainKey("From");
    }

    @Test
    void withoutAMessagingServiceTheFromNumberIsUsed() {
        sender(null, "+15005550006", Duration.ofSeconds(10)).send(MESSAGE);

        assertThat(twilio.lastRequest().form()).containsEntry("From", "+15005550006")
                .doesNotContainKey("MessagingServiceSid");
    }

    @Test
    void aRefusedMessageIsRejectedWithTwilioCodeButNotTheFullNumber() {
        twilio.answer(400, """
                {"code": 21211, "message": "The 'To' number +919876543210 is not a valid phone number.",
                 "status": 400}""");

        assertThatThrownBy(() -> sender(MESSAGING_SERVICE_SID, null, Duration.ofSeconds(10)).send(MESSAGE))
                .isInstanceOf(SmsRejectedException.class)
                .hasMessage("Twilio refused the SMS to *********3210 with HTTP 400, error code 21211")
                .message().doesNotContain("9876543210");
    }

    @Test
    void tooManyRequestsAndServerErrorsAreNotRejections() {
        twilio.answer(429, "{\"code\": 20429}");
        assertThatThrownBy(() -> sender(MESSAGING_SERVICE_SID, null, Duration.ofSeconds(10)).send(MESSAGE))
                .isInstanceOf(RestClientResponseException.class);

        twilio.answer(503, "{}");
        assertThatThrownBy(() -> sender(MESSAGING_SERVICE_SID, null, Duration.ofSeconds(10)).send(MESSAGE))
                .isInstanceOf(RestClientResponseException.class)
                .isNotInstanceOf(SmsRejectedException.class);
    }

    @Test
    void aSlowTwilioIsGivenUpOnAfterTheReadTimeout() {
        twilio.answerAfter(Duration.ofSeconds(2));

        assertThatThrownBy(() -> sender(MESSAGING_SERVICE_SID, null, Duration.ofMillis(200)).send(MESSAGE))
                .isInstanceOf(ResourceAccessException.class);
    }

    private TwilioSmsSender sender(String messagingServiceSid, String fromNumber, Duration readTimeout) {
        return TwilioSmsSender.create(RestClient.builder(), new SmsProperties.Twilio(twilio.baseUrl(), ACCOUNT_SID,
                "auth-token", messagingServiceSid, fromNumber, Duration.ofSeconds(2), readTimeout));
    }
}
