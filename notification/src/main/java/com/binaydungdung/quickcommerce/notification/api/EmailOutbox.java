package com.binaydungdung.quickcommerce.notification.api;

/**
 * Queues an email in the caller's transaction. It is sent after the transaction commits, and never if it rolls back.
 * Without a transaction there is nothing to tie the email to, so adding one fails.
 */
public interface EmailOutbox {

    void add(EmailMessage message);
}
