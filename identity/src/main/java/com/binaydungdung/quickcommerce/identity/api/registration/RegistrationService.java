package com.binaydungdung.quickcommerce.identity.api.registration;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

/**
 * Registers a customer in two steps, so that only the owner of an email can create an account with it. The first
 * step takes the email, password and display name, and emails a one-time link. It answers the same whether or not
 * the email already has an account. The second step uses the token from that link to create the account and log it
 * in. Until then nobody can log in with the email and password.
 */
public interface RegistrationService {

    /** Fails only with WeakPassword, which does not depend on the email. */
    Result<Void, AuthenticationFailure> startRegistration(StartRegistrationCommand command);

    Result<TokenPair, AuthenticationFailure> confirmRegistration(ConfirmRegistrationCommand command);
}