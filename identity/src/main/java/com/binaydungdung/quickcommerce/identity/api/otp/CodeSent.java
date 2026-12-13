package com.binaydungdung.quickcommerce.identity.api.otp;

import java.time.Duration;

/**
 * The answer to asking for a code. It is the same whether or not a code was sent, so the app can show "the code
 * expires in 5 minutes, ask again in 30 seconds" without learning whether the number has an account.
 */
public record CodeSent(Duration expiresIn, Duration askAgainAfter) {
}
