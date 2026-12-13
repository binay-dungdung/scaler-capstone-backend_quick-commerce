package com.binaydungdung.quickcommerce.shared.ratelimit;

import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter.Decision;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimiterTest {

    private static final RateLimit THREE_PER_MINUTE = new RateLimit(3, Duration.ofMinutes(1));
    private static final Duration PAUSE = Duration.ofSeconds(5);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    private final MovableClock clock = new MovableClock(Instant.parse("2026-11-25T10:00:00Z"));
    private final String key = "test:" + UUID.randomUUID();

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

    @Test
    void tryAcquireWhenLimitUsedShouldMakeCallerWaitForNextWindow() {
        RateLimiter limiter = new RateLimiter(redis, PAUSE, clock);

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isTrue();
        }
        Decision fourth = limiter.tryAcquire(key, THREE_PER_MINUTE);

        assertThat(fourth.allowed()).isFalse();
        assertThat(fourth.retryAfter()).isEqualTo(Duration.ofSeconds(80));
    }

    @Test
    void tryAcquireShouldCountPreviousWindowLessAsWindowGoesOn() {
        RateLimiter limiter = new RateLimiter(redis, PAUSE, clock);
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(key, THREE_PER_MINUTE);
        }

        clock.moveBy(Duration.ofSeconds(60));
        Decision atWindowStart = limiter.tryAcquire(key, THREE_PER_MINUTE);
        clock.moveBy(Duration.ofSeconds(19));
        Decision early = limiter.tryAcquire(key, THREE_PER_MINUTE);
        clock.moveBy(Duration.ofSeconds(1));
        Decision onTime = limiter.tryAcquire(key, THREE_PER_MINUTE);

        assertThat(atWindowStart.retryAfter()).isEqualTo(Duration.ofSeconds(20));
        assertThat(early.allowed()).isFalse();
        assertThat(early.retryAfter()).isEqualTo(Duration.ofSeconds(1));
        assertThat(onTime.allowed()).isTrue();
        assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isFalse();
    }

    @Test
    void tryAcquireWhenRetriedWhileBlockedShouldNotLengthenWait() {
        RateLimiter limiter = new RateLimiter(redis, PAUSE, clock);
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(key, THREE_PER_MINUTE);
        }

        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).retryAfter()).isEqualTo(Duration.ofSeconds(80));
        }
        clock.moveBy(Duration.ofSeconds(80));

        assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isTrue();
    }

    @Test
    void tryAcquireWhenTwoPeriodsQuietShouldAllowWholeLimit() {
        RateLimiter limiter = new RateLimiter(redis, PAUSE, clock);
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(key, THREE_PER_MINUTE);
        }

        clock.moveBy(Duration.ofMinutes(2));

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isTrue();
        }
        assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isFalse();
    }

    @Test
    void tryAcquireShouldCountEachKeySeparately() {
        RateLimiter limiter = new RateLimiter(redis, PAUSE, clock);
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(key, THREE_PER_MINUTE);
        }

        assertThat(limiter.tryAcquire(key + ":other", THREE_PER_MINUTE).allowed()).isTrue();
    }

    @Test
    void tryAcquireShouldExpireWindowCounterAfterTwoPeriods() {
        new RateLimiter(redis, PAUSE, clock).tryAcquire(key, THREE_PER_MINUTE);
        long window = clock.millis() / THREE_PER_MINUTE.period().toMillis();

        Long ttl = redis.getExpire(RateLimiter.windowKey(key, window));

        assertThat(redis.opsForValue().get(RateLimiter.windowKey(key, window))).isEqualTo("1");
        assertThat(ttl).isBetween(61L, 120L);
    }

    @Test
    void tryAcquireWhenManyInstancesAtOnceShouldNeverExceedLimit() throws Exception {
        RateLimit tenPerHour = new RateLimit(10, Duration.ofHours(1));
        List<RateLimiter> instances = List.of(new RateLimiter(redis, PAUSE, clock), new RateLimiter(redis, PAUSE, clock));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                RateLimiter instance = instances.get(i % 2);
                calls.add(() -> instance.tryAcquire(key, tenPerHour).allowed());
            }
            long allowed = 0;
            for (Future<Boolean> result : pool.invokeAll(calls)) {
                allowed += result.get() ? 1 : 0;
            }

            assertThat(allowed).isEqualTo(10);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquireWhenRedisFailsShouldAllowAndPause() {
        StringRedisTemplate brokenRedis = mock(StringRedisTemplate.class);
        when(brokenRedis.execute(any(SessionCallback.class)))
                .thenThrow(new RedisConnectionFailureException("connection refused"));
        RateLimiter limiter = new RateLimiter(brokenRedis, PAUSE, clock);

        assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isTrue();
        clock.moveBy(PAUSE.minusMillis(1));
        assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isTrue();
        verify(brokenRedis, times(1)).execute(any(SessionCallback.class));

        clock.moveBy(Duration.ofMillis(1));
        assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE).allowed()).isTrue();
        verify(brokenRedis, times(2)).execute(any(SessionCallback.class));
    }

    @Test
    void tryAcquireWhenRedisIsUnreachableShouldAllow() {
        LettuceConnectionFactory nowhere = new LettuceConnectionFactory("localhost", 1);
        nowhere.afterPropertiesSet();
        nowhere.start();
        try {
            RateLimiter limiter = new RateLimiter(new StringRedisTemplate(nowhere), PAUSE, clock);

            assertThat(limiter.tryAcquire(key, THREE_PER_MINUTE)).isEqualTo(Decision.ALLOWED);
        } finally {
            nowhere.destroy();
        }
    }
}