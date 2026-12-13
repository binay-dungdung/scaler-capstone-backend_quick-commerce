package com.binaydungdung.quickcommerce.identity.login.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Keeps a copy in Redis of whether a session is active, so the check on every request rarely needs the database.
 * The database stays the source of truth: when a key is missing or Redis cannot be reached, the caller asks the
 * database and stores the answer here.
 *
 * <p>An "active" entry lives for a short time and never replaces an "ended" one. An "ended" entry replaces
 * anything and lives until every access token of the session has expired. So a lost "ended" write can leave a
 * session usable for at most the active TTL, and a slow "active" write can never undo a logout.
 *
 * <p>After a Redis error the cache answers {@link Status#UNKNOWN} without calling Redis for a short pause, so an
 * outage costs one slow call per pause instead of one per request.
 */
public class SessionStatusCache {

    public enum Status { ACTIVE, ENDED, UNKNOWN }

    static final String KEY_PREFIX = "identity:session-status:";
    static final String ACTIVE = "active";
    static final String ENDED = "ended";

    private static final Logger log = LoggerFactory.getLogger(SessionStatusCache.class);

    private final StringRedisTemplate redis;
    private final Duration activeTtl;
    private final Duration endedTtl;
    private final Duration pauseAfterFailure;
    private final Clock clock;
    private volatile Instant pausedUntil = Instant.MIN;

    public SessionStatusCache(StringRedisTemplate redis, Duration activeTtl, Duration endedTtl,
                              Duration pauseAfterFailure, Clock clock) {
        this.redis = Objects.requireNonNull(redis, "redis must not be null");
        this.activeTtl = Objects.requireNonNull(activeTtl, "activeTtl must not be null");
        this.endedTtl = Objects.requireNonNull(endedTtl, "endedTtl must not be null");
        this.pauseAfterFailure = Objects.requireNonNull(pauseAfterFailure, "pauseAfterFailure must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public Status status(UUID sessionId) {
        String value = call(() -> redis.opsForValue().get(key(sessionId)));
        if (ACTIVE.equals(value)) {
            return Status.ACTIVE;
        }
        if (ENDED.equals(value)) {
            return Status.ENDED;
        }
        return Status.UNKNOWN;
    }

    public void rememberActive(UUID sessionId) {
        call(() -> redis.opsForValue().setIfAbsent(key(sessionId), ACTIVE, activeTtl));
    }

    public void rememberEnded(UUID sessionId) {
        call(() -> {
            redis.opsForValue().set(key(sessionId), ENDED, endedTtl);
            return null;
        });
    }

    static String key(UUID sessionId) {
        return KEY_PREFIX + sessionId;
    }

    private <T> T call(Supplier<T> command) {
        if (clock.instant().isBefore(pausedUntil)) {
            return null;
        }
        try {
            return command.get();
        } catch (DataAccessException e) {
            pausedUntil = clock.instant().plus(pauseAfterFailure);
            log.warn("Redis call failed, checking sessions in the database only for the next {}: {}",
                    pauseAfterFailure, e.getMessage());
            return null;
        }
    }
}