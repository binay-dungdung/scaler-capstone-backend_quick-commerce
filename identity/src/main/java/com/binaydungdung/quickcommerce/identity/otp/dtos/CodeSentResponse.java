package com.binaydungdung.quickcommerce.identity.otp.dtos;

import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
import io.swagger.v3.oas.annotations.media.Schema;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record CodeSentResponse(
        @Schema(requiredMode = REQUIRED, example = "300", description = "How long a code sent now works")
        long expiresInSeconds,
        @Schema(requiredMode = REQUIRED, example = "30",
                description = "How long the app should wait before offering to send a new code")
        long askAgainAfterSeconds
) {

    public static CodeSentResponse of(CodeSent sent) {
        return new CodeSentResponse(sent.expiresIn().toSeconds(), sent.askAgainAfter().toSeconds());
    }
}
