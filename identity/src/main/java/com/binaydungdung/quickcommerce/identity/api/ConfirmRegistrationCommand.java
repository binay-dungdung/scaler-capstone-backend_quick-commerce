package com.binaydungdung.quickcommerce.identity.api;

public record ConfirmRegistrationCommand(String rawToken, ClientInfo client) {
}