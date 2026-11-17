package com.binaydungdung.quickcommerce.identity.repository;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;

import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository {

    RefreshTokenRecord save(RefreshTokenRecord record);

    Optional<RefreshTokenRecord> findByTokenHash(String tokenHash);

    int revokeFamily(UUID familyId);

    int revokeAllForAccount(AccountId accountId);
}