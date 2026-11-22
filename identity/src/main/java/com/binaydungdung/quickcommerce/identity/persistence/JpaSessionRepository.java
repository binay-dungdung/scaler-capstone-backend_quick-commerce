package com.binaydungdung.quickcommerce.identity.persistence;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Session;
import com.binaydungdung.quickcommerce.identity.repository.SessionRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Repository
class JpaSessionRepository implements SessionRepository {

    private final SessionDao dao;

    JpaSessionRepository(SessionDao dao) {
        this.dao = dao;
    }

    @Override
    @Transactional
    public Session save(Session session) {
        SessionEntity entity = dao.findById(session.id().value())
                .orElseGet(() -> new SessionEntity(session.id().value(), session.accountId().value(),
                        session.createdAt()));
        entity.update(session.userAgent(), session.ipAddress(), session.lastUsedAt(), session.revokedAt());
        dao.save(entity);
        return session;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActive(SessionId id) {
        return dao.existsByIdAndRevokedAtIsNull(id.value());
    }

    @Override
    @Transactional
    public void updateLastUsedAt(SessionId id, Instant lastUsedAt) {
        dao.updateLastUsedAt(id.value(), lastUsedAt);
    }

    @Override
    @Transactional
    public boolean revoke(SessionId id, AccountId accountId, Instant revokedAt) {
        return dao.revoke(id.value(), accountId.value(), revokedAt) == 1;
    }

    @Override
    @Transactional
    public int revokeAllForAccount(AccountId accountId, Instant revokedAt) {
        return dao.revokeAllForAccount(accountId.value(), revokedAt);
    }
}