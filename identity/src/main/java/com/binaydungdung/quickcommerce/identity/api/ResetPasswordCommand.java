package com.binaydungdung.quickcommerce.identity.api;

public record ResetPasswordCommand(String rawToken, String rawPassword) {
}