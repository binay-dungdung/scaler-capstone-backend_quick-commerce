package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** Razorpay answers a list request with a collection of entities under "items". */
@JsonIgnoreProperties(ignoreUnknown = true)
record RazorpayList<T>(List<T> items) {

    RazorpayList {
        items = items == null ? List.of() : List.copyOf(items);
    }
}