package com.binaydungdung.quickcommerce.notification.api;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;

import java.util.Objects;

/** toString leaves the body out, because the body holds a code that works like a password. */
public record SmsMessage(MobileNumber to, String body) {

    public SmsMessage {
        Objects.requireNonNull(to, "to must not be null");
        Objects.requireNonNull(body, "body must not be null");
    }

    @Override
    public String toString() {
        return "SmsMessage[to=" + to.masked() + "]";
    }
}
