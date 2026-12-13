package com.binaydungdung.quickcommerce.identity.api.passwordreset;

public record ResetPasswordCommand(String rawToken, String rawPassword) {
}