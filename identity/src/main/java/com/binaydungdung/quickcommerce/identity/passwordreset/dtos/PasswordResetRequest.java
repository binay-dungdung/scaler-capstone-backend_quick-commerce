package com.binaydungdung.quickcommerce.identity.passwordreset.dtos;

import com.binaydungdung.quickcommerce.identity.api.passwordreset.RequestPasswordResetCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record PasswordResetRequest(
        @Schema(requiredMode = REQUIRED, format = "email", example = "binay@example.com")
        @NotBlank @Email @Size(max = 254) String email
) {

    public RequestPasswordResetCommand toCommand() {
        return new RequestPasswordResetCommand(email);
    }
}