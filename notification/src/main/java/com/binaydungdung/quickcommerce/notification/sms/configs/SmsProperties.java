package com.binaydungdung.quickcommerce.notification.sms.configs;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * sender picks how SMS leave the app: log, the default, only writes them to the log, and twilio sends them through
 * Twilio's Messages API. Twilio needs the account SID and auth token, and either a messaging service SID (MG...) or a
 * from number in E.164 form; a messaging service wins when both are set. Without them, twilio stops the app at
 * startup. Sending happens on up to threads background threads, with at most queueSize messages waiting; an SMS
 * beyond that is dropped and counted, and the person asks again.
 */
@ConfigurationProperties("notification.sms")
public record SmsProperties(Sender sender, Integer threads, Integer queueSize, Twilio twilio) {

    public enum Sender {
        LOG,
        TWILIO
    }

    public SmsProperties {
        sender = sender == null ? Sender.LOG : sender;
        threads = threads == null ? 4 : threads;
        queueSize = queueSize == null ? 500 : queueSize;
        twilio = twilio == null ? new Twilio(null, null, null, null, null, null, null) : twilio;
        if (threads < 1 || threads > 64) {
            throw new IllegalArgumentException("notification.sms.threads must be between 1 and 64");
        }
        if (queueSize < 1) {
            throw new IllegalArgumentException("notification.sms.queue-size must be at least 1");
        }
        if (sender == Sender.TWILIO) {
            twilio.requireComplete();
        }
    }

    public record Twilio(URI baseUrl, String accountSid, String authToken, String messagingServiceSid,
                         String fromNumber, Duration connectTimeout, Duration readTimeout) {

        private static final Pattern ACCOUNT_SID = Pattern.compile("AC[0-9a-fA-F]{32}");
        private static final Pattern MESSAGING_SERVICE_SID = Pattern.compile("MG[0-9a-fA-F]{32}");

        public Twilio {
            baseUrl = baseUrl == null ? URI.create("https://api.twilio.com") : baseUrl;
            accountSid = blankToNull(accountSid);
            authToken = blankToNull(authToken);
            messagingServiceSid = blankToNull(messagingServiceSid);
            fromNumber = blankToNull(fromNumber);
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
        }

        public void requireComplete() {
            if (accountSid == null || !ACCOUNT_SID.matcher(accountSid).matches()) {
                throw new IllegalArgumentException(
                        "notification.sms.twilio.account-sid must be set to the account SID (AC and 32 hex digits)");
            }
            if (authToken == null) {
                throw new IllegalArgumentException("notification.sms.twilio.auth-token must be set");
            }
            if (messagingServiceSid != null && !MESSAGING_SERVICE_SID.matcher(messagingServiceSid).matches()) {
                throw new IllegalArgumentException(
                        "notification.sms.twilio.messaging-service-sid must be MG and 32 hex digits");
            }
            if (messagingServiceSid == null && fromNumber == null) {
                throw new IllegalArgumentException(
                        "notification.sms.twilio needs messaging-service-sid or from-number");
            }
            if (fromNumber != null && !fromNumber.matches(MobileNumber.E164_PATTERN)) {
                throw new IllegalArgumentException(
                        "notification.sms.twilio.from-number must be in E.164 form, such as +15005550006");
            }
        }

        /** Keeps the auth token out of logs and actuator output. */
        @Override
        public String toString() {
            return "Twilio[baseUrl=%s, accountSid=%s, authToken=****, messagingServiceSid=%s, fromNumber=%s]"
                    .formatted(baseUrl, accountSid, messagingServiceSid, fromNumber);
        }

        private static String blankToNull(String value) {
            return value == null || value.isBlank() ? null : value.strip();
        }
    }
}
