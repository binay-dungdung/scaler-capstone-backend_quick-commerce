package com.binaydungdung.quickcommerce.identity.token.models;

import java.time.Instant;

public record IssuedAccessToken(String token, Instant expiresAt) {
}