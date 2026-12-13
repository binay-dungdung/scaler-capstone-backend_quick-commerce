package com.binaydungdung.quickcommerce.ordering.controllers;

import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

/** The error bodies for a failed order change, the same for customers and stores. */
final class OrderProblems {

    private OrderProblems() {
    }

    static ResponseEntity<?> of(OrderChangeFailure failure) {
        if (failure instanceof OrderChangeFailure.OrderNotFound) {
            return notFound();
        }
        if (failure instanceof OrderChangeFailure.NotAllowed notAllowed) {
            return Problems.of(HttpStatus.CONFLICT, "STATUS_CHANGE_NOT_ALLOWED",
                    "The order cannot move from " + notAllowed.from() + " to " + notAllowed.to(),
                    Map.of("status", notAllowed.from()));
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    static ResponseEntity<?> notFound() {
        return Problems.of(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "There is no order with this id");
    }
}