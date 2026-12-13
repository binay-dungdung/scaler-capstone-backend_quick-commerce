package com.binaydungdung.quickcommerce.messaging.api;

/**
 * A message whose value is not the JSON of the event its headers name. Trying again cannot help, so a consumer's
 * retries skip it and it goes straight to the dead-letter topic.
 */
public class UnreadableEventException extends RuntimeException {

    public UnreadableEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
