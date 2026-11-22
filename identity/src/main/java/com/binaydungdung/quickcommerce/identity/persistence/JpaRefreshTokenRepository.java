package com.binaydungdung.quickcommerce.identity.persistence;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.repository.RefreshTokenRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Repository
class JpaRefreshTokenRepository implements RefreshTokenRepository {

    private final RefreshTokenDao dao;

    JpaRefreshTokenRepository(RefreshTokenDao dao) {
        this.dao = dao;
    }

    @Override
    @Transactional
    public RefreshTokenRecord save(RefreshTokenRecord record) {
        RefreshTokenEntity entity = dao.findById(record.id())
                .orElseGet(() -> new RefreshTokenEntity(record.id(), record.accountId().value(),
                        record.sessionId().value(), record.tokenHash(), record.issuedAt(), record.expiresAt()));
        entity.update(record.isRevoked(), record.replacedByTokenId());
        dao.save(entity);
        return record;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RefreshTokenRecord> findByTokenHash(String tokenHash) {
        return dao.findByTokenHash(tokenHash).map(JpaRefreshTokenRepository::toDomain);
    }

    @Override
    @Transactional
    public boolean markReplaced(UUID tokenId, UUID replacedByTokenId) {
        return dao.markReplaced(tokenId, replacedByTokenId) == 1;
    }

    @Override
    @Transactional
    public int revokeAllForSession(SessionId sessionId) {
        return dao.revokeAllForSession(sessionId.value());
    }

    @Override
    @Transactional
    public int revokeAllForAccount(AccountId accountId) {
        return dao.revokeAllForAccount(accountId.value());
    }

    private static RefreshTokenRecord toDomain(RefreshTokenEntity entity) {
        return RefreshTokenRecord.restore(entity.id(), new AccountId(entity.accountId()),
                new SessionId(entity.sessionId()), entity.tokenHash(), entity.issuedAt(), entity.expiresAt(),
                entity.revoked(), entity.replacedByTokenId());
    }
}