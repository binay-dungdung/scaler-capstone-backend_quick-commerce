package com.binaydungdung.quickcommerce.identity.api;

import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;

public interface AuthenticationService {

    Result<TokenPair, AuthenticationFailure> register(RegisterAccountCommand command);

    Result<TokenPair, AuthenticationFailure> login(LoginCommand command);

    Result<TokenPair, AuthenticationFailure> refresh(RefreshCommand command);

    void logout(AccountId accountId, SessionId sessionId);

    Result<Integer, AuthenticationFailure> revokeAllSessions(AccountId accountId);

    boolean isSessionActive(SessionId sessionId);
}