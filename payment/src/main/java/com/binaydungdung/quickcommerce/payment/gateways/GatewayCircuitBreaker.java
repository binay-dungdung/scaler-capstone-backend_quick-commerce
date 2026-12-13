package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Stops calling a gateway that keeps failing. After failuresToOpen failures in a row the circuit opens: for openFor no
 * call is made and each one fails at once with {@link CircuitOpenException}, so a customer does not wait for a timeout
 * and new payments go to a fallback gateway straight away. After that, one trial call goes through while the others
 * are still refused. If it works the circuit closes; if it fails the circuit stays open for another openFor. Any
 * success resets the count of failures in a row.
 *
 * <p>Every exception from the call counts as a failure, not only {@link GatewayUnavailableException}: an answer we
 * cannot read is as much a sign of trouble at the gateway as a timeout.
 *
 * <p>Each instance of the app keeps its own circuits in memory. Every instance sees the same gateway, so each one
 * finds out on its own within a few calls; sharing the state through Redis would add a network call to every gateway
 * call and a new way to fail.
 */
public class GatewayCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(GatewayCircuitBreaker.class);

    private final GatewayName gateway;
    private final int failuresToOpen;
    private final Duration openFor;
    private final Clock clock;

    private int failuresInARow;
    /** Null while the circuit is closed. */
    private Instant openUntil;
    private boolean trialRunning;

    public GatewayCircuitBreaker(GatewayName gateway, int failuresToOpen, Duration openFor, Clock clock) {
        this.gateway = Objects.requireNonNull(gateway, "gateway must not be null");
        if (failuresToOpen < 1) {
            throw new IllegalArgumentException("failuresToOpen must be at least 1");
        }
        if (openFor.isNegative() || openFor.isZero()) {
            throw new IllegalArgumentException("openFor must be positive");
        }
        this.failuresToOpen = failuresToOpen;
        this.openFor = openFor;
        this.clock = clock;
    }

    public GatewayName gateway() {
        return gateway;
    }

    /** Makes the call unless the circuit is open, and records whether it worked. */
    public <T> T call(Supplier<T> call) {
        if (!tryStart()) {
            throw new CircuitOpenException(gateway + " is not called after " + failuresToOpen
                    + " failures in a row; its circuit is open");
        }
        boolean worked = false;
        try {
            T result = call.get();
            worked = true;
            return result;
        } finally {
            if (worked) {
                recordSuccess();
            } else {
                recordFailure();
            }
        }
    }

    /** True while calls are refused: the circuit is open and no trial call may start, or one is running. */
    public synchronized boolean refusesCalls() {
        return openUntil != null && (trialRunning || clock.instant().isBefore(openUntil));
    }

    private synchronized boolean tryStart() {
        if (openUntil == null) {
            return true;
        }
        if (trialRunning || clock.instant().isBefore(openUntil)) {
            return false;
        }
        trialRunning = true;
        log.info("{} circuit lets one trial call through", gateway);
        return true;
    }

    private synchronized void recordSuccess() {
        if (openUntil != null) {
            log.info("{} answered again; its circuit is closed", gateway);
        }
        failuresInARow = 0;
        openUntil = null;
        trialRunning = false;
    }

    private synchronized void recordFailure() {
        failuresInARow++;
        if (trialRunning) {
            trialRunning = false;
            openUntil = clock.instant().plus(openFor);
            log.warn("{} failed its trial call; its circuit stays open for {}", gateway, openFor);
        } else if (openUntil == null && failuresInARow >= failuresToOpen) {
            openUntil = clock.instant().plus(openFor);
            log.warn("{} failed {} times in a row; its circuit is open for {}", gateway, failuresInARow, openFor);
        }
    }
}
