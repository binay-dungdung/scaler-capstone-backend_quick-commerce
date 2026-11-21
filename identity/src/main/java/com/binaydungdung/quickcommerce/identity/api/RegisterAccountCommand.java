package com.binaydungdung.quickcommerce.identity.api;

public record RegisterAccountCommand(String email, String rawPassword, String displayName, ClientInfo client) {
}