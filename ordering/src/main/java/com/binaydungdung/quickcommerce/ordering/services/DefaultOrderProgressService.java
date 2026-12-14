package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgress;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgressService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.models.Order;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class DefaultOrderProgressService implements OrderProgressService {

    private final OrderRepository orders;

    public DefaultOrderProgressService(OrderRepository orders) {
        this.orders = orders;
    }

    @Override
    public Optional<OrderProgress> findProgress(OrderId orderId) {
        return orders.findById(orderId.value()).map(DefaultOrderProgressService::progress);
    }

    private static OrderProgress progress(Order order) {
        return new OrderProgress(new OrderId(order.getId()), new AccountId(order.getAccountId()),
                new StoreId(order.getStoreId()), order.getStatus(), order.getPlacedAt(), order.getPromisedBy(),
                order.getHistory().stream()
                        .map(change -> new OrderStatusChange(change.getStatus(), change.getChangedAt(),
                                change.getSource(),
                                change.getChangedBy() == null ? null : new AccountId(change.getChangedBy())))
                        .toList());
    }
}
