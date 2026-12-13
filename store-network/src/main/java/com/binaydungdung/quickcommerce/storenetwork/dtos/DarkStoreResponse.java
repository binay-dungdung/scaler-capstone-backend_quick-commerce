package com.binaydungdung.quickcommerce.storenetwork.dtos;

import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record DarkStoreResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) String name,
        @Schema(requiredMode = REQUIRED) String address,
        @Schema(requiredMode = REQUIRED) double latitude,
        @Schema(requiredMode = REQUIRED) double longitude,
        @Schema(requiredMode = REQUIRED) int serviceRadiusMeters,
        @Schema(requiredMode = REQUIRED, example = "Asia/Kolkata") String timeZone,
        @Schema(requiredMode = REQUIRED) StoreStatus status,
        @Schema(requiredMode = REQUIRED, description = "Monday to Sunday; a missing day is closed")
        List<Hours> openingHours,
        @Schema(requiredMode = REQUIRED) Instant createdAt
) {

    public record Hours(
            @Schema(requiredMode = REQUIRED, example = "MONDAY") String day,
            @Schema(requiredMode = REQUIRED, type = "string", example = "06:00") String opensAt,
            @Schema(requiredMode = REQUIRED, type = "string", example = "02:00") String closesAt
    ) {

        public static Hours of(OpeningHours hours) {
            return new Hours(hours.day().name(), hours.opensAt().toString(), hours.closesAt().toString());
        }
    }

    public static DarkStoreResponse of(DarkStoreDetails store) {
        return new DarkStoreResponse(store.id().value(), store.name(), store.address(), store.location().latitude(),
                store.location().longitude(), store.serviceRadiusMeters(), store.timeZone().getId(), store.status(),
                store.openingHours().stream().map(Hours::of).toList(), store.createdAt());
    }
}