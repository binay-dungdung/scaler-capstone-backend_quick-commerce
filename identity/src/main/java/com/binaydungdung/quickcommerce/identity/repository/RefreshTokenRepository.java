package com.binaydungdung.quickcommerce.identity.repository;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;

import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository {

    RefreshTokenRecord save(RefreshTokenRecord record);

    Optional<RefreshTokenRecord> findByTokenHash(String tokenHash);

    /** Marks the token as used only if it is still active. Returns false when another request already used it. */
    boolean markReplaced(UUID tokenId, UUID replacedByTokenId);

    int revokeAllForSession(SessionId sessionId);

    int revokeAllForAccount(AccountId accountId);
}