package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.CodeSent;
import io.swagger.v3.oas.annotations.media.Schema;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record CodeSentResponse(
        @Schema(requiredMode = REQUIRED, example = "300", description = "How long a code sent now works")
        long expiresInSeconds,
        @Schema(requiredMode = REQUIRED, example = "30",
                description = "How long the app should wait before offering to send a new code")
        long askAgainAfterSeconds
) {

    static CodeSentResponse of(CodeSent sent) {
        return new CodeSentResponse(sent.expiresIn().toSeconds(), sent.askAgainAfter().toSeconds());
    }
}
