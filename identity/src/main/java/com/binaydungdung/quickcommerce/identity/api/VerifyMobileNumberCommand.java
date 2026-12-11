package com.binaydungdung.quickcommerce.identity.api;

public record VerifyMobileNumberCommand(AccountId accountId, MobileNumber mobileNumber, String code) {
}
