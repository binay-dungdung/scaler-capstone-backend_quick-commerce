package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The fields we read of a Razorpay order. amount is in the currency's smallest unit, such as paise. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RazorpayOrder(String id, long amount, String currency, String receipt, String status) {
}