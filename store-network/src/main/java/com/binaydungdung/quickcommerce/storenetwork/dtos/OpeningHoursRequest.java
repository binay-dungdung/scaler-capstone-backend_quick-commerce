package com.binaydungdung.quickcommerce.storenetwork.dtos;

import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalTime;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record OpeningHoursRequest(
        @Schema(requiredMode = REQUIRED, example = "MONDAY")
        @NotNull DayOfWeek day,
        @Schema(requiredMode = REQUIRED, type = "string", example = "06:00",
                description = "Local time in the store's time zone")
        @NotNull LocalTime opensAt,
        @Schema(requiredMode = REQUIRED, type = "string", example = "02:00",
                description = "Local time. If it is not after opensAt, the store closes on the next day, so 00:00 "
                        + "to 00:00 is open all day")
        @NotNull LocalTime closesAt
) {

    OpeningHours toOpeningHours() {
        return new OpeningHours(day, opensAt, closesAt);
    }
}