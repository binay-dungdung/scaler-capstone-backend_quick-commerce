package com.binaydungdung.quickcommerce.identity.api.login;

public record LoginCommand(String email, String rawPassword, ClientInfo client) {
}