package com.binaydungdung.quickcommerce.identity.security;

import java.time.Instant;

public record IssuedAccessToken(String token, Instant expiresAt) {
}