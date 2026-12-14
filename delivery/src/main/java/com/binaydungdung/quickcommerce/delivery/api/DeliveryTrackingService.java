package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;

import java.util.Optional;

/**
 * What a customer sees of their order on its way. It reads only the delivery module's own tables, so the tracking
 * server can answer it without the ordering module.
 */
public interface DeliveryTrackingService {

    /** The delivery of the customer's order; empty when the order is not theirs or is not packed yet. */
    Optional<DeliveryTracking> trackDelivery(AccountId customerId, OrderId orderId);
}
