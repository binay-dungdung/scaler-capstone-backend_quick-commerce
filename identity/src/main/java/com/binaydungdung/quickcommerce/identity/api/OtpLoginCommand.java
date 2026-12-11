package com.binaydungdung.quickcommerce.identity.api;

/** displayName is only used, and then needed, when no account holds the number, to sign up. It may be null. */
public record OtpLoginCommand(MobileNumber mobileNumber, String code, String displayName, ClientInfo client) {
}
