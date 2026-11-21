package com.binaydungdung.quickcommerce.identity.api;

public record LoginCommand(String email, String rawPassword, ClientInfo client) {
}