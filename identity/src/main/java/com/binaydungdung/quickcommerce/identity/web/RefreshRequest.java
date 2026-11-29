package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.RefreshCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record RefreshRequest(
        @Schema(requiredMode = REQUIRED,
                description = "The refresh token from the last register, login or refresh. It works once.")
        @NotBlank @Size(max = 256) String refreshToken
) {

    RefreshCommand toCommand() {
        return new RefreshCommand(refreshToken);
    }
}