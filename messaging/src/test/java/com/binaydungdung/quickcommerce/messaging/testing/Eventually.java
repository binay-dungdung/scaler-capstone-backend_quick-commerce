package com.binaydungdung.quickcommerce.messaging.testing;

import java.time.Duration;

/**
 * Waits for something that happens in the background, such as a Kafka consumer acting on an event: runs the check
 * every 50 ms until it passes, and fails with its last error after the timeout.
 */
public final class Eventually {

    public static final Duration TIMEOUT = Duration.ofSeconds(20);

    private Eventually() {
    }

    public static void eventually(Check check) {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (true) {
            try {
                check.run();
                return;
            } catch (AssertionError | Exception e) {
                if (System.nanoTime() > deadline) {
                    throw e instanceof AssertionError assertion ? assertion
                            : new AssertionError("The check still failed after " + TIMEOUT, e);
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting", e);
            }
        }
    }

    @FunctionalInterface
    public interface Check {

        void run() throws Exception;
    }
}
