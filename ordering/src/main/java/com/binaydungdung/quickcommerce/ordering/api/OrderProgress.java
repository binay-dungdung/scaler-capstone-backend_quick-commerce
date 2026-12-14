package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.List;

/**
 * Where an order is on its way, without its items, address or payment: what live updates show before the order's
 * events start to arrive. The history has one entry per change, the same entries as on {@link OrderStatusChanged}, so
 * its size tells which of the two is newer.
 */
public record OrderProgress(OrderId orderId, AccountId customerId, StoreId storeId, OrderStatus status,
                            Instant placedAt, Instant promisedBy, List<OrderStatusChange> history) {

    public OrderProgress {
        history = List.copyOf(history);
    }
}
