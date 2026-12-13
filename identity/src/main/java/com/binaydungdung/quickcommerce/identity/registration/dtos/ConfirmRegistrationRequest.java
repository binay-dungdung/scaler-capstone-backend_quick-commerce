package com.binaydungdung.quickcommerce.identity.registration.dtos;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.registration.ConfirmRegistrationCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record ConfirmRegistrationRequest(
        @Schema(requiredMode = REQUIRED, description = "The token after \"#token=\" in the emailed link")
        @NotBlank @Size(max = 100) String token
) {

    public ConfirmRegistrationCommand toCommand(ClientInfo client) {
        return new ConfirmRegistrationCommand(token, client);
    }
}