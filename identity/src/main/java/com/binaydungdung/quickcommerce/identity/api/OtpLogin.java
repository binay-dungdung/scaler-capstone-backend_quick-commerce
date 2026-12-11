package com.binaydungdung.quickcommerce.identity.api;

/** signedUp is true when the code made a new account for the number, false when it logged in to the one holding it. */
public record OtpLogin(TokenPair tokens, boolean signedUp) {
}
