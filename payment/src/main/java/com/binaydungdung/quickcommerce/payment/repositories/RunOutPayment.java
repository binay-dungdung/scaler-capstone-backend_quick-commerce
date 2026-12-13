package com.binaydungdung.quickcommerce.payment.repositories;

import java.time.Instant;
import java.util.UUID;

/**
 * A pending payment whose time ran out. Runs of the expiry job page through them by (expiresAt, id), so a payment that
 * stays pending, because its gateway cannot be asked, is not read again in the same run.
 */
public record RunOutPayment(UUID id, Instant expiresAt) {

    /** Comes before every payment. */
    public static final RunOutPayment START = new RunOutPayment(new UUID(0, 0), Instant.EPOCH);
}
