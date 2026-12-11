package com.binaydungdung.quickcommerce.identity.api;

import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;

/**
 * Adds a mobile number to a signed-in account once its owner proves they have the phone, by typing in a code sent to
 * it. A number is on at most one account. When another account verifies a number, the number moves to it, because
 * telecom operators give numbers that are no longer used to new people, and whoever has the phone now has proved it.
 * The account that loses the number gets an email. An account signed up with the number alone never loses it, because
 * the number is its only way to log in.
 */
public interface MobileNumberService {

    /** Fails with CountryNotSupported. */
    Result<CodeSent, AuthenticationFailure> sendVerificationCode(AccountId accountId, MobileNumber mobileNumber);

    /**
     * Saves the number on the account and returns the account. Fails with InvalidOrExpiredCode, or
     * MobileNumberHasOwnAccount when the number belongs to an account signed up with it alone.
     */
    Result<AccountDetails, AuthenticationFailure> verifyMobileNumber(VerifyMobileNumberCommand command);

    /**
     * Returns false when the account had no number; OTP login then stops working for the account. Fails with
     * MobileNumberNeededToLogIn when the account has no email and password.
     */
    Result<Boolean, AuthenticationFailure> removeMobileNumber(AccountId accountId);
}
