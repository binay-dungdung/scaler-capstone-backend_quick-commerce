package com.binaydungdung.quickcommerce.identity.api.registration;

public record StartRegistrationCommand(String email, String rawPassword, String displayName) {
}