package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Opens after 3 failures in a row, for 30 seconds. */
class GatewayCircuitBreakerTest {

    private final MovableClock clock = new MovableClock(NOW);
    private final GatewayCircuitBreaker breaker =
            new GatewayCircuitBreaker(GatewayName.RAZORPAY, 3, Duration.ofSeconds(30), clock);
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void callWhenGatewayWorksShouldCallItAndPassAnswerOn() {
        assertThat(breaker.call(this::answer)).isEqualTo("answer 1");
        assertThat(breaker.call(this::answer)).isEqualTo("answer 2");

        assertThat(breaker.refusesCalls()).isFalse();
        assertThat(breaker.gateway()).isEqualTo(GatewayName.RAZORPAY);
    }

    @Test
    void callWhenThreeFailuresInARowShouldRefuseForThirtySeconds() {
        failTimes(3);

        assertThat(breaker.refusesCalls()).isTrue();
        assertThatThrownBy(() -> breaker.call(this::answer))
                .isInstanceOf(CircuitOpenException.class)
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("RAZORPAY");
        clock.moveBy(Duration.ofSeconds(29));
        assertThatThrownBy(() -> breaker.call(this::answer)).isInstanceOf(CircuitOpenException.class);
        assertThat(calls).hasValue(3);
    }

    @Test
    void callWhenSuccessBetweenFailuresShouldRestartCount() {
        failTimes(2);
        breaker.call(this::answer);
        failTimes(2);

        assertThat(breaker.refusesCalls()).isFalse();
        assertThat(breaker.call(this::answer)).isEqualTo("answer 6");
    }

    @Test
    void callWhenTrialAfterThirtySecondsWorksShouldClose() {
        failTimes(3);
        clock.moveBy(Duration.ofSeconds(30));

        assertThat(breaker.refusesCalls()).isFalse();
        assertThat(breaker.call(this::answer)).isEqualTo("answer 4");

        assertThat(breaker.refusesCalls()).isFalse();
        assertThat(breaker.call(this::answer)).isEqualTo("answer 5");
    }

    @Test
    void callWhenTrialFailsShouldStayOpenAnotherThirtySeconds() {
        failTimes(3);
        clock.moveBy(Duration.ofSeconds(30));

        failTimes(1);

        assertThat(breaker.refusesCalls()).isTrue();
        clock.moveBy(Duration.ofSeconds(29));
        assertThatThrownBy(() -> breaker.call(this::answer)).isInstanceOf(CircuitOpenException.class);
        clock.moveBy(Duration.ofSeconds(1));
        assertThat(breaker.call(this::answer)).isEqualTo("answer 5");
    }

    @Test
    void callWhenTrialIsRunningShouldRefuseOtherCalls() throws Exception {
        failTimes(3);
        clock.moveBy(Duration.ofSeconds(30));
        CountDownLatch trialStarted = new CountDownLatch(1);
        CountDownLatch finishTrial = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<String> trial = executor.submit(() -> breaker.call(() -> {
                trialStarted.countDown();
                await(finishTrial);
                return "trial";
            }));
            assertThat(trialStarted.await(5, TimeUnit.SECONDS)).isTrue();

            assertThat(breaker.refusesCalls()).isTrue();
            assertThatThrownBy(() -> breaker.call(this::answer)).isInstanceOf(CircuitOpenException.class);

            finishTrial.countDown();
            assertThat(trial.get(5, TimeUnit.SECONDS)).isEqualTo("trial");
            assertThat(breaker.call(this::answer)).isEqualTo("answer 4");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void callWhenAnyExceptionShouldCountFailureAndRethrow() {
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> breaker.call(() -> {
                throw new IllegalStateException("an answer we cannot read");
            })).isInstanceOf(IllegalStateException.class);
        }

        assertThat(breaker.refusesCalls()).isTrue();
    }

    @Test
    void createWhenSettingsAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new GatewayCircuitBreaker(GatewayName.STRIPE, 0, Duration.ofSeconds(30), clock))
                .hasMessageContaining("failuresToOpen");
        assertThatThrownBy(() -> new GatewayCircuitBreaker(GatewayName.STRIPE, 3, Duration.ZERO, clock))
                .hasMessageContaining("openFor");
    }

    private String answer() {
        return "answer " + calls.incrementAndGet();
    }

    private void failTimes(int times) {
        for (int i = 0; i < times; i++) {
            assertThatThrownBy(() -> breaker.call(() -> {
                calls.incrementAndGet();
                throw new GatewayUnavailableException("read timed out");
            })).isInstanceOf(GatewayUnavailableException.class).isNotInstanceOf(CircuitOpenException.class);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
