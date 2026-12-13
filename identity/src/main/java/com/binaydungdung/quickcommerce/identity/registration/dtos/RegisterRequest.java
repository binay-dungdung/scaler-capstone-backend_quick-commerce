package com.binaydungdung.quickcommerce.identity.registration.dtos;

import com.binaydungdung.quickcommerce.identity.api.registration.StartRegistrationCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/**
 * Checks only the shape of the input. Password rules (length, 72-byte limit) stay in the service so there is
 * one place that decides what a valid password is.
 */
public record RegisterRequest(
        @Schema(requiredMode = REQUIRED, format = "email", example = "binay@example.com")
        @NotBlank @Email @Size(max = 254) String email,
        @Schema(requiredMode = REQUIRED, description = "At least 8 characters and at most 72 bytes in UTF-8",
                example = "long-enough")
        @NotNull @Size(max = 256) String password,
        @Schema(requiredMode = REQUIRED, example = "Binay")
        @NotBlank @Size(max = 100) String displayName
) {

    public StartRegistrationCommand toCommand() {
        return new StartRegistrationCommand(email, password, displayName);
    }
}