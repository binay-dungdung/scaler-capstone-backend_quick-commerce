package com.binaydungdung.quickcommerce.liveupdates.dtos;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;

/** The end event on a customer's stream: the order is DELIVERED or CANCELLED, and the stream ends after this. */
public record OrderEndUpdate(OrderStatus status) {
}
