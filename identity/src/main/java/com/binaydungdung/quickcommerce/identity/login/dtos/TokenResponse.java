package com.binaydungdung.quickcommerce.identity.login.dtos;

import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record TokenResponse(
        @Schema(requiredMode = REQUIRED, example = "Bearer")
        String tokenType,
        @Schema(requiredMode = REQUIRED, description = "Send as Authorization: Bearer <accessToken>")
        String accessToken,
        @Schema(requiredMode = REQUIRED, example = "2026-11-28T10:15:00Z")
        Instant accessTokenExpiresAt,
        @Schema(requiredMode = REQUIRED, description = "Keep it secret. Use it once with /api/v1/auth/refresh.")
        String refreshToken,
        @Schema(requiredMode = REQUIRED, example = "2026-12-28T10:00:00Z")
        Instant refreshTokenExpiresAt
) {
    public static TokenResponse from(TokenPair tokens) {
        return new TokenResponse("Bearer", tokens.accessToken(), tokens.accessTokenExpiresAt(),
                tokens.refreshToken(), tokens.refreshTokenExpiresAt());
    }
}