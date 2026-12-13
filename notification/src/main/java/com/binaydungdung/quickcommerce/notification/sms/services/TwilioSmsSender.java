package com.binaydungdung.quickcommerce.notification.sms.services;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.sms.configs.SmsProperties;
import com.binaydungdung.quickcommerce.notification.sms.exceptions.SmsRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;

/**
 * Twilio's Messages API over HTTPS with Spring's RestClient, signed in with the account SID and auth token (HTTP
 * Basic). Twilio answers 201 once it has queued the message. A 4xx answer other than 429 is about this message, such
 * as a number that cannot get SMS, so it is thrown as {@link SmsRejectedException}; anything else may pass later.
 *
 * <p>SMS to Indian numbers must use a sender ID and a text template registered on DLT, which a Twilio messaging service
 * can carry. A trial Twilio account sends only to numbers verified in its console, which is enough for testing.
 */
public class TwilioSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(TwilioSmsSender.class);

    private final RestClient client;
    private final String accountSid;
    private final String messagingServiceSid;
    private final String fromNumber;

    TwilioSmsSender(RestClient client, String accountSid, String messagingServiceSid, String fromNumber) {
        this.client = client;
        this.accountSid = accountSid;
        this.messagingServiceSid = messagingServiceSid;
        this.fromNumber = fromNumber;
    }

    /** A client that gives up after the timeouts, so a slow Twilio holds a sending thread only for that long. */
    public static TwilioSmsSender create(RestClient.Builder builder, SmsProperties.Twilio twilio) {
        twilio.requireComplete();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(twilio.connectTimeout()).build());
        requests.setReadTimeout(twilio.readTimeout());
        RestClient client = builder.clone()
                .baseUrl(twilio.baseUrl().toString())
                .requestFactory(requests)
                .defaultHeaders(headers -> headers.setBasicAuth(twilio.accountSid(), twilio.authToken()))
                .build();
        log.info("SMS go through Twilio account {}", twilio.accountSid());
        return new TwilioSmsSender(client, twilio.accountSid(), twilio.messagingServiceSid(), twilio.fromNumber());
    }

    @Override
    public void send(SmsMessage message) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", message.to().value());
        form.add("Body", message.body());
        if (messagingServiceSid != null) {
            form.add("MessagingServiceSid", messagingServiceSid);
        } else {
            form.add("From", fromNumber);
        }
        try {
            client.post()
                    .uri("/2010-04-01/Accounts/{accountSid}/Messages.json", accountSid)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status >= 400 && status < 500 && status != 429) {
                throw new SmsRejectedException("Twilio refused the SMS to " + message.to().masked() + " with HTTP "
                        + status + ", error code " + errorCode(e));
            }
            throw e;
        }
    }

    /** Only Twilio's error code is kept, because its message repeats the full number. */
    private static String errorCode(RestClientResponseException e) {
        try {
            TwilioError error = e.getResponseBodyAs(TwilioError.class);
            return error == null || error.code() == null ? "unknown" : error.code().toString();
        } catch (RuntimeException unreadable) {
            return "unknown";
        }
    }

    record TwilioError(Integer code) {
    }
}
