package com.binaydungdung.quickcommerce.identity.passwordreset.dtos;

import com.binaydungdung.quickcommerce.identity.api.passwordreset.ResetPasswordCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** Password rules stay in the service, as for register. */
public record ConfirmPasswordResetRequest(
        @Schema(requiredMode = REQUIRED, description = "The token after \"#token=\" in the emailed link")
        @NotBlank @Size(max = 100) String token,
        @Schema(requiredMode = REQUIRED, description = "At least 8 characters and at most 72 bytes in UTF-8",
                example = "new-long-enough")
        @NotNull @Size(max = 256) String password
) {

    public ResetPasswordCommand toCommand() {
        return new ResetPasswordCommand(token, password);
    }
}