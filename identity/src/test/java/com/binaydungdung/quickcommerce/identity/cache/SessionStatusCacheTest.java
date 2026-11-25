package com.binaydungdung.quickcommerce.identity.cache;

import com.binaydungdung.quickcommerce.identity.TestRedis;
import com.binaydungdung.quickcommerce.identity.cache.SessionStatusCache.Status;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SessionStatusCacheTest {

    private static final Duration ACTIVE_TTL = Duration.ofMinutes(1);
    private static final Duration ENDED_TTL = Duration.ofMinutes(15).plusSeconds(30);
    private static final Duration PAUSE = Duration.ofSeconds(5);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    private final MovableClock clock = new MovableClock(Instant.parse("2026-11-24T10:00:00Z"));
    private final UUID sessionId = UUID.randomUUID();
    private SessionStatusCache cache;

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(TestRedis.host(), TestRedis.port());
        connectionFactory.afterPropertiesSet();
        connectionFactory.start();
        redis = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        connectionFactory.destroy();
    }

    @BeforeEach
    void setUp() {
        cache = new SessionStatusCache(redis, ACTIVE_TTL, ENDED_TTL, PAUSE, clock);
    }

    @Test
    void aSessionNobodyStoredIsUnknown() {
        assertThat(cache.status(sessionId)).isEqualTo(Status.UNKNOWN);
    }

    @Test
    void anActiveSessionIsKeptOnlyForTheActiveTtl() {
        cache.rememberActive(sessionId);

        assertThat(cache.status(sessionId)).isEqualTo(Status.ACTIVE);
        assertThat(redis.getExpire(SessionStatusCache.key(sessionId), TimeUnit.SECONDS)).isBetween(55L, 60L);
    }

    @Test
    void anEndedSessionIsKeptUntilItsAccessTokensHaveExpired() {
        cache.rememberEnded(sessionId);

        assertThat(cache.status(sessionId)).isEqualTo(Status.ENDED);
        assertThat(redis.getExpire(SessionStatusCache.key(sessionId), TimeUnit.SECONDS)).isBetween(925L, 930L);
    }

    @Test
    void endedReplacesActive() {
        cache.rememberActive(sessionId);
        cache.rememberEnded(sessionId);

        assertThat(cache.status(sessionId)).isEqualTo(Status.ENDED);
    }

    @Test
    void activeNeverReplacesEnded() {
        cache.rememberEnded(sessionId);
        cache.rememberActive(sessionId);

        assertThat(cache.status(sessionId)).isEqualTo(Status.ENDED);
    }

    @Test
    void theKeyNamesTheSessionSoItCanBeFoundInRedis() {
        cache.rememberEnded(sessionId);

        assertThat(redis.opsForValue().get("identity:session-status:" + sessionId)).isEqualTo("ended");
    }

    @Test
    void afterARedisErrorTheCacheSaysUnknownAndLeavesRedisAloneForThePause() {
        StringRedisTemplate brokenRedis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(brokenRedis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("connection refused"));
        SessionStatusCache brokenCache = new SessionStatusCache(brokenRedis, ACTIVE_TTL, ENDED_TTL, PAUSE, clock);

        assertThat(brokenCache.status(sessionId)).isEqualTo(Status.UNKNOWN);
        clock.moveBy(PAUSE.minusMillis(1));
        assertThat(brokenCache.status(sessionId)).isEqualTo(Status.UNKNOWN);
        brokenCache.rememberEnded(sessionId);
        verify(values, times(1)).get(anyString());

        clock.moveBy(Duration.ofMillis(1));
        assertThat(brokenCache.status(sessionId)).isEqualTo(Status.UNKNOWN);
        verify(values, times(2)).get(anyString());
    }

    @Test
    void anUnreachableRedisIsUnknownNotAnError() {
        LettuceConnectionFactory nowhere = new LettuceConnectionFactory("localhost", 1);
        nowhere.afterPropertiesSet();
        nowhere.start();
        try {
            SessionStatusCache unreachable =
                    new SessionStatusCache(new StringRedisTemplate(nowhere), ACTIVE_TTL, ENDED_TTL, PAUSE, clock);

            assertThat(unreachable.status(sessionId)).isEqualTo(Status.UNKNOWN);
            unreachable.rememberEnded(sessionId);
        } finally {
            nowhere.destroy();
        }
    }

    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void moveBy(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}