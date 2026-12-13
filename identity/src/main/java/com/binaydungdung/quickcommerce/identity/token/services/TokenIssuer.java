package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.token.models.IssuedAccessToken;

import java.time.Duration;

public interface TokenIssuer {

    IssuedAccessToken issueAccessToken(Account account, SessionId sessionId);

    String newRefreshToken();

    String hashRefreshToken(String rawToken);

    Duration refreshTokenTtl();
}