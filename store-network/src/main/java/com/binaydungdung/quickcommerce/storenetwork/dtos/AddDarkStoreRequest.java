package com.binaydungdung.quickcommerce.storenetwork.dtos;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.api.AddDarkStoreCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.ZoneId;
import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** An unknown time zone, day or time is not valid JSON for these types, so it gets 400 MALFORMED_REQUEST. */
public record AddDarkStoreRequest(
        @Schema(requiredMode = REQUIRED, example = "Koramangala 5th Block")
        @NotBlank @Size(max = 100) String name,
        @Schema(requiredMode = REQUIRED, example = "80 Feet Road, Koramangala 5th Block, Bengaluru 560095")
        @NotBlank @Size(max = 300) String address,
        @Schema(requiredMode = REQUIRED, example = "12.9352")
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @Schema(requiredMode = REQUIRED, example = "77.6245")
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        @Schema(requiredMode = REQUIRED, example = "3000", description = "Straight-line distance the store delivers to")
        @NotNull @Min(100) @Max(15_000) Integer serviceRadiusMeters,
        @Schema(requiredMode = REQUIRED, type = "string", example = "Asia/Kolkata",
                description = "IANA time zone the opening hours are in")
        @NotNull ZoneId timeZone,
        @Schema(requiredMode = REQUIRED, description = "One entry per open day; a day that is not listed is closed")
        @NotEmpty @Size(max = 7) @OneEntryPerDay List<@NotNull @Valid OpeningHoursRequest> openingHours
) {

    public AddDarkStoreCommand toCommand() {
        return new AddDarkStoreCommand(name, address, new GeoPoint(latitude, longitude), serviceRadiusMeters,
                timeZone, openingHours.stream().map(OpeningHoursRequest::toOpeningHours).toList());
    }
}