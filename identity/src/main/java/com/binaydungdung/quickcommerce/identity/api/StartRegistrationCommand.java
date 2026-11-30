package com.binaydungdung.quickcommerce.identity.api;

public record StartRegistrationCommand(String email, String rawPassword, String displayName) {
}