package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.domain.Account;

import java.time.Duration;

public interface TokenIssuer {

    IssuedAccessToken issueAccessToken(Account account);

    String issueOpaqueRefreshToken();

    String hashOpaqueToken(String rawToken);

    Duration refreshTokenTtl();
}