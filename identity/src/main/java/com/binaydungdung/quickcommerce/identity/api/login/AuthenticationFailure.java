package com.binaydungdung.quickcommerce.identity.api.login;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

import java.util.List;

public sealed interface AuthenticationFailure {

    record EmailAlreadyRegistered(String email) implements AuthenticationFailure {
    }

    record WeakPassword(String reason) implements AuthenticationFailure {
    }

    record InvalidCredentials() implements AuthenticationFailure {
    }

    record AccountLocked() implements AuthenticationFailure {
    }

    record InvalidOrExpiredRefreshToken() implements AuthenticationFailure {
    }

    record RefreshTokenReuseDetected(AccountId accountId) implements AuthenticationFailure {
    }

    record InvalidOrExpiredRegistrationLink() implements AuthenticationFailure {
    }

    record InvalidOrExpiredPasswordResetLink() implements AuthenticationFailure {
    }

    record InvalidOrExpiredCode() implements AuthenticationFailure {
    }

    /** The code was right for a number no account holds, so a display name is needed to sign up. */
    record DisplayNameRequired() implements AuthenticationFailure {
    }

    /** No code goes to a number outside these country codes. */
    record CountryNotSupported(List<String> countryCodes) implements AuthenticationFailure {

        public CountryNotSupported {
            countryCodes = List.copyOf(countryCodes);
        }
    }

    /** The account has no email and password, so removing its number would leave no way to log in. */
    record MobileNumberNeededToLogIn() implements AuthenticationFailure {
    }

    /**
     * The number is the only way to log in to the account that holds it, which was signed up with the number alone, so
     * it cannot move to another account. Whoever has the phone can log in to that account instead.
     */
    record MobileNumberHasOwnAccount() implements AuthenticationFailure {
    }
}
