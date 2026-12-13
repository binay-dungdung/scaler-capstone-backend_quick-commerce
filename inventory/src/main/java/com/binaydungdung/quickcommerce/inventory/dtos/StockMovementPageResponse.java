package com.binaydungdung.quickcommerce.inventory.dtos;

import com.binaydungdung.quickcommerce.inventory.api.MovementKind;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementDetails;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementPage;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record StockMovementPageResponse(
        @Schema(requiredMode = REQUIRED, description = "Newest first") List<Movement> movements,
        @Schema(requiredMode = REQUIRED, description = "Counting from 0") int page,
        @Schema(requiredMode = REQUIRED) int size,
        @Schema(requiredMode = REQUIRED, description = "True if the next page has movements") boolean hasMore
) {

    public record Movement(
            @Schema(requiredMode = REQUIRED) UUID id,
            @Schema(requiredMode = REQUIRED, example = "RECEIVED") MovementKind kind,
            @Schema(requiredMode = REQUIRED, example = "24") int quantity,
            @Schema(description = "Only for WRITTEN_OFF", example = "DAMAGED") WriteOffReason writeOffReason,
            @Schema(description = "Only for RESERVED, PICKED, RELEASED and EXPIRED") UUID reservationId,
            @Schema(description = "The account that recorded a receipt or write-off; null for a reservation's "
                + "movements") UUID recordedBy,
            @Schema(requiredMode = REQUIRED) Instant recordedAt
    ) {

        public static Movement of(StockMovementDetails movement) {
            return new Movement(movement.id(), movement.kind(), movement.quantity(), movement.writeOffReason(),
                    movement.reservationId() == null ? null : movement.reservationId().value(),
                    movement.recordedBy() == null ? null : movement.recordedBy().value(), movement.recordedAt());
        }
    }

    public static StockMovementPageResponse of(StockMovementPage page) {
        return new StockMovementPageResponse(page.movements().stream().map(Movement::of).toList(), page.page(),
                page.size(), page.hasMore());
    }
}
