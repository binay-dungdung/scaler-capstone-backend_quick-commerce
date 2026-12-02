package com.binaydungdung.quickcommerce.identity.api;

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
}