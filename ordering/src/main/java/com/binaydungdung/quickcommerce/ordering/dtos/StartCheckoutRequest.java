package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryAddress;
import com.binaydungdung.quickcommerce.ordering.api.StartCheckoutCommand;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** There is no cart in the request: checkout always takes the caller's own cart. */
public record StartCheckoutRequest(
        @Schema(requiredMode = REQUIRED, example = "Flat 4B, 12th Main, Indiranagar, Bengaluru",
            description = "The address the rider reads")
        @NotBlank @Size(max = DeliveryAddress.MAX_TEXT_LENGTH) String address,
        @Schema(requiredMode = REQUIRED, example = "12.9716")
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @Schema(requiredMode = REQUIRED, example = "77.6412")
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
) {

    public StartCheckoutCommand toCommand(AccountId accountId) {
        return new StartCheckoutCommand(accountId,
                new DeliveryAddress(address, new GeoPoint(latitude, longitude)));
    }
}