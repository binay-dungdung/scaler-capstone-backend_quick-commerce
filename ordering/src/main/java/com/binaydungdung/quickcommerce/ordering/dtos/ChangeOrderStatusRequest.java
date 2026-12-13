package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record ChangeOrderStatusRequest(
        @Schema(requiredMode = REQUIRED, example = "PICKING", description = "The status to move the order to")
        @NotNull OrderStatus status
) {
}