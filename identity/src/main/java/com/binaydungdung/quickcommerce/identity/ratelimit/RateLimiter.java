package com.binaydungdung.quickcommerce.identity.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A sliding window limit per key, counted in Redis so every server instance shares the same count. Time is cut into
 * windows of one period, and each window has its own counter. A request is allowed when the current window's count
 * plus the part of the previous window's count that still falls inside the last period stays within the limit. With
 * 10 per 15 minutes, a request 5 minutes into a window counts the previous window at two thirds.
 *
 * <p>The counter goes up with INCR, which Redis runs one at a time, so two instances can never both get the same
 * count. The increment, its expiry and the read of the previous window run in one MULTI/EXEC transaction. A denied
 * request takes its increment back, so waiting callers are not punished for retrying.
 *
 * <p>When Redis cannot be reached, requests go ahead without a limit, and the limiter skips Redis for a short pause
 * so an outage costs one slow call per pause instead of one per request. Login stays usable during an outage, and the
 * BCrypt cost still slows down password guessing.
 */
public class RateLimiter {

    public record Decision(boolean allowed, Duration retryAfter) {

        public static final Decision ALLOWED = new Decision(true, Duration.ZERO);

        public static Decision denied(Duration retryAfter) {
            return new Decision(false, retryAfter);
        }
    }

    static final String KEY_PREFIX = "identity:rate-limit:";

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final StringRedisTemplate redis;
    private final Duration pauseAfterFailure;
    private final Clock clock;
    private volatile Instant pausedUntil = Instant.MIN;

    public RateLimiter(StringRedisTemplate redis, Duration pauseAfterFailure, Clock clock) {
        this.redis = Objects.requireNonNull(redis, "redis must not be null");
        this.pauseAfterFailure = Objects.requireNonNull(pauseAfterFailure, "pauseAfterFailure must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public Decision tryAcquire(String key, RateLimit limit) {
        if (clock.instant().isBefore(pausedUntil)) {
            return Decision.ALLOWED;
        }
        long period = limit.period().toMillis();
        long now = clock.millis();
        long window = now / period;
        long elapsed = now - window * period;
        String currentKey = windowKey(key, window);
        try {
            List<Object> results = redis.execute(countAndReadPrevious(currentKey, windowKey(key, window - 1), period));
            long current = (Long) results.get(0);
            long previous = results.get(2) == null ? 0 : Long.parseLong((String) results.get(2));
            if (previous * (period - elapsed) + current * period <= limit.requests() * period) {
                return Decision.ALLOWED;
            }
            redis.opsForValue().decrement(currentKey);
            return Decision.denied(Duration.ofMillis(waitMillis(limit.requests(), period, elapsed, current - 1, previous)));
        } catch (DataAccessException e) {
            pausedUntil = clock.instant().plus(pauseAfterFailure);
            log.warn("Redis call failed, letting auth requests through without a rate limit for the next {}: {}",
                    pauseAfterFailure, e.getMessage());
            return Decision.ALLOWED;
        }
    }

    /**
     * How long until one more request fits, if no other request comes in. current and previous are the counts without
     * the denied request. If it fits later in this window, that is when the previous window's share has shrunk
     * enough. Otherwise it is in the next window, once this window's share has shrunk enough.
     */
    static long waitMillis(long limit, long period, long elapsed, long current, long previous) {
        if (current + 1 <= limit) {
            long elapsedNeeded = ceilDiv(period * (previous - (limit - current - 1)), previous);
            return Math.max(1, elapsedNeeded - elapsed);
        }
        long elapsedNeededNext = ceilDiv(period * (current - (limit - 1)), current);
        return period - elapsed + elapsedNeededNext;
    }

    static String windowKey(String key, long window) {
        return KEY_PREFIX + key + ":" + window;
    }

    /** The current window's key lives two periods, so it can still be read as the previous window. */
    private static SessionCallback<List<Object>> countAndReadPrevious(String currentKey, String previousKey,
                                                                      long period) {
        return new SessionCallback<>() {
            @Override
            @SuppressWarnings("unchecked")
            public <K, V> List<Object> execute(RedisOperations<K, V> operations) {
                RedisOperations<String, String> redis = (RedisOperations<String, String>) operations;
                redis.multi();
                redis.opsForValue().increment(currentKey);
                redis.expire(currentKey, Duration.ofMillis(2 * period));
                redis.opsForValue().get(previousKey);
                return redis.exec();
            }
        };
    }

    private static long ceilDiv(long dividend, long divisor) {
        return -Math.floorDiv(-dividend, divisor);
    }
}