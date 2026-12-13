package com.binaydungdung.quickcommerce.identity.api.account;

/**
 * Emails an account at the address it has now, for other modules that know the account but not its email. The email
 * goes through the outbox in the caller's transaction, so it is sent if and only if the caller's change is committed.
 */
public interface AccountEmailService {

    /**
     * Queues the email, starting with a greeting by the account's display name. Must run inside the caller's
     * transaction. Returns false, and queues nothing, when no account has the id or the account has no email (it was
     * signed up with a mobile number alone).
     */
    boolean emailAccount(AccountId accountId, String subject, String body);
}
