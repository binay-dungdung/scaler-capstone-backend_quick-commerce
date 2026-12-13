package com.binaydungdung.quickcommerce.notification.sms.services;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.sms.exceptions.SmsRejectedException;

/**
 * Hands an SMS to a provider. A failure is thrown. An {@link SmsRejectedException} means the provider refused this
 * message, for example because the number cannot get SMS, and sending it again cannot help.
 */
public interface SmsSender {

    void send(SmsMessage message);
}
