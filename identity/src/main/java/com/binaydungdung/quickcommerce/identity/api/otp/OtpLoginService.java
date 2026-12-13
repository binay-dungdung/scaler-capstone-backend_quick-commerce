package com.binaydungdung.quickcommerce.identity.api.otp;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;

/**
 * Logs in, or signs up, with a code sent by SMS to a mobile number, in two steps. The first step sends a code to any
 * number in an allowed country and answers the same whether or not the number has an account. The second step checks
 * the code. If an account holds the number, it starts a session there, like logging in with a password. If none does,
 * it creates an account with the display name, no email and no password, and starts its first session.
 */
public interface OtpLoginService {

    /** Fails with CountryNotSupported. */
    Result<CodeSent, AuthenticationFailure> sendLoginCode(MobileNumber mobileNumber);

    /**
     * Fails with InvalidOrExpiredCode, AccountLocked, or DisplayNameRequired when the right code is for a number with
     * no account and no display name was given; the code then keeps working, so the caller can send it again with one.
     */
    Result<OtpLogin, AuthenticationFailure> loginWithCode(OtpLoginCommand command);
}
