package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;

/**
 * riderId and assignedAt are null while the delivery waits for a rider. version goes up by one with every change, as
 * on {@link DeliveryStatusChanged}.
 */
public record DeliveryDetails(OrderId orderId, StoreId storeId, DeliveryStatus status, AccountId riderId,
                              Instant packedAt, Instant assignedAt, Instant pickedUpAt, Instant deliveredAt,
                              long version) {
}
