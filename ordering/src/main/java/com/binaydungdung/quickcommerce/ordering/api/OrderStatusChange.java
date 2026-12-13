package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

import java.time.Instant;

/**
 * One step in an order's history: the status it moved to, when, and who moved it. source is null for changes made
 * before this was recorded. changedBy is the customer's, the store staff's or the rider's account, and null for a
 * payment.
 */
public record OrderStatusChange(OrderStatus status, Instant changedAt, StatusChangeSource source,
                                AccountId changedBy) {
}
