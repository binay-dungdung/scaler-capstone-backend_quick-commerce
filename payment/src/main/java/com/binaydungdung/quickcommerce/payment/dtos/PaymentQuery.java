package com.binaydungdung.quickcommerce.payment.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** A missing or invalid order id gets 400 VALIDATION_FAILED. */
public record PaymentQuery(@Parameter(required = true) @NotNull UUID orderId) {
}