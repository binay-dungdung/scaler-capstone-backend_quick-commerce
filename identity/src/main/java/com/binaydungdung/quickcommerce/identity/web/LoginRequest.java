package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.LoginCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record LoginRequest(
        @Schema(requiredMode = REQUIRED, example = "binay@example.com")
        @NotBlank @Size(max = 254) String email,
        @Schema(requiredMode = REQUIRED, example = "long-enough")
        @NotNull @Size(max = 256) String password
) {

    LoginCommand toCommand(ClientInfo client) {
        return new LoginCommand(email, password, client);
    }
}