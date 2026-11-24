package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.RegisterAccountCommand;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Checks only the shape of the input. Password rules (length, 72-byte limit) stay in the service so there is
 * one place that decides what a valid password is.
 */
public record RegisterRequest(
    @NotBlank @Email @Size(max = 254) String email,
    @NotNull @Size(max = 256) String password,
    @NotBlank @Size(max = 100) String displayName
) {

    RegisterAccountCommand toCommand(ClientInfo client) {
        return new RegisterAccountCommand(email, password, displayName, client);
    }
}