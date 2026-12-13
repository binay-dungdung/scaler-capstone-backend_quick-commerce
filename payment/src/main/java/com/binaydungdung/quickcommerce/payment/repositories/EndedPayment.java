package com.binaydungdung.quickcommerce.payment.repositories;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;

import java.time.Instant;
import java.util.UUID;

/**
 * An ended, unpaid payment whose gateway order is still open. Runs of the closing job page through them by
 * (endedAt, id), so one whose gateway cannot be reached is not read again in the same run. gateway is the column's
 * text, since a native query cannot hand over an enum.
 */
public record EndedPayment(UUID id, Instant endedAt, String gateway, String gatewayOrderId) {

    /** Comes before every payment. */
    public static final EndedPayment START = new EndedPayment(new UUID(0, 0), Instant.EPOCH, null, null);

    public GatewayName gatewayName() {
        return GatewayName.valueOf(gateway);
    }
}
