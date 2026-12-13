package com.binaydungdung.quickcommerce.notification.sms.services;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Used until the app is connected to an SMS provider. It sends nothing. At INFO it logs only the last four digits of
 * the number, because the text holds a login code. At DEBUG it logs the whole text, which is how a developer gets the
 * code on a local machine.
 */
public class LoggingSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingSmsSender.class);

    @Override
    public void send(SmsMessage message) {
        log.info("No SMS provider is set up, so the SMS to {} was not sent", message.to().masked());
        log.debug("SMS to {}\n\n{}", message.to().value(), message.body());
    }
}
