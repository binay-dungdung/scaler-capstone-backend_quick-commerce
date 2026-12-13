package com.binaydungdung.quickcommerce.identity.api.otp;

import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;

/** signedUp is true when the code made a new account for the number, false when it logged in to the one holding it. */
public record OtpLogin(TokenPair tokens, boolean signedUp) {
}
