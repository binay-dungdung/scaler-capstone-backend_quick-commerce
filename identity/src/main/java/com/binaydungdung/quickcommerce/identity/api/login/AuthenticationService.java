package com.binaydungdung.quickcommerce.identity.api.login;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.registration.RegistrationService;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

public interface AuthenticationService {

    /**
     * Creates the account and logs it in. The caller must have checked that the person owns the email, which
     * {@link RegistrationService} does with the emailed link. The HTTP API never calls this directly.
     */
    Result<TokenPair, AuthenticationFailure> register(RegisterAccountCommand command);

    Result<TokenPair, AuthenticationFailure> login(LoginCommand command);

    Result<TokenPair, AuthenticationFailure> refresh(RefreshCommand command);

    void logout(AccountId accountId, SessionId sessionId);

    Result<Integer, AuthenticationFailure> revokeAllSessions(AccountId accountId);

    boolean isSessionActive(SessionId sessionId);
}