package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;

import java.time.Duration;

public interface TokenIssuer {

    IssuedAccessToken issueAccessToken(Account account, SessionId sessionId);

    String newRefreshToken();

    String hashRefreshToken(String rawToken);

    Duration refreshTokenTtl();
}