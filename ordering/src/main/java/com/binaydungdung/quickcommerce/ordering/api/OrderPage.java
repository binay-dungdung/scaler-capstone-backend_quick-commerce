package com.binaydungdung.quickcommerce.ordering.api;

import java.util.List;

/** One page of orders. {@code hasMore} says whether the next page has any. */
public record OrderPage(List<OrderDetails> orders, int page, int size, boolean hasMore) {

    public OrderPage {
        orders = List.copyOf(orders);
    }
}