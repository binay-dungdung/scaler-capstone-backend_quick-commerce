package com.binaydungdung.quickcommerce.notification.api;

/**
 * Sends an SMS once the caller's transaction commits, and never if it rolls back. The caller does not wait for the
 * provider, and a failure is never thrown back to it.
 */
public interface SmsService {

    void sendAfterCommit(SmsMessage message);
}
