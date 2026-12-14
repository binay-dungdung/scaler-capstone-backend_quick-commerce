package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;

import java.util.Objects;
import java.util.UUID;

/**
 * Whether a session is still active: Redis first, the database when Redis has no answer, and the database's answer is
 * then kept in Redis. The identity server checks every access token this way, and so does every other server, which
 * reads the same Redis keys and the same table, so a logout takes effect everywhere at once.
 */
public class SessionCheck {

    private final SessionRepository sessions;
    private final SessionStatusCache cache;

    public SessionCheck(SessionRepository sessions, SessionStatusCache cache) {
        this.sessions = Objects.requireNonNull(sessions, "sessions must not be null");
        this.cache = Objects.requireNonNull(cache, "cache must not be null");
    }

    public boolean isActive(UUID sessionId) {
        return switch (cache.status(sessionId)) {
            case ACTIVE -> true;
            case ENDED -> false;
            case UNKNOWN -> {
                boolean active = sessions.isActive(sessionId);
                if (active) {
                    cache.rememberActive(sessionId);
                } else {
                    cache.rememberEnded(sessionId);
                }
                yield active;
            }
        };
    }
}
