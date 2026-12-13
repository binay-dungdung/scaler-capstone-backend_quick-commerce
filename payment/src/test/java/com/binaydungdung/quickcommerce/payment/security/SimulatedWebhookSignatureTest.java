package com.binaydungdung.quickcommerce.payment.security;

import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.WEBHOOK_SECRET;
import static org.assertj.core.api.Assertions.assertThat;

class SimulatedWebhookSignatureTest {

    private static final String BODY = """
            {"id":"evt_1","type":"payment.captured","gatewayOrderId":"order_1"}""";
    private static final String TIMESTAMP = String.valueOf(NOW.getEpochSecond());

    private final MovableClock clock = new MovableClock(NOW);
    private final SimulatedWebhookSignature signature =
            new SimulatedWebhookSignature(WEBHOOK_SECRET, Duration.ofMinutes(5), clock);

    @Test
    void isValidWhenSignedJustNowShouldReturnTrue() {
        String sent = signature.sign(NOW, BODY);

        assertThat(sent).hasSize(64).matches("[0-9a-f]+");
        assertThat(signature.isValid(TIMESTAMP, sent, BODY)).isTrue();
        assertThat(signature.isValid(TIMESTAMP, sent.toUpperCase(), BODY)).isTrue();
    }

    @Test
    void isValidWhenBodyTimestampOrSecretChangedShouldReturnFalse() {
        String sent = signature.sign(NOW, BODY);
        SimulatedWebhookSignature someoneElse =
                new SimulatedWebhookSignature("another-secret-of-at-least-32-characters", Duration.ofMinutes(5), clock);

        assertThat(signature.isValid(TIMESTAMP, sent, BODY.replace("order_1", "order_2"))).isFalse();
        assertThat(signature.isValid(String.valueOf(NOW.getEpochSecond() - 1), sent, BODY)).isFalse();
        assertThat(signature.isValid(TIMESTAMP, someoneElse.sign(NOW, BODY), BODY)).isFalse();
    }

    @Test
    void isValidWhenTimestampIsOldShouldReturnFalse() {
        String sent = signature.sign(NOW, BODY);

        clock.moveBy(Duration.ofMinutes(5));
        assertThat(signature.isValid(TIMESTAMP, sent, BODY)).isTrue();
        clock.moveBy(Duration.ofSeconds(1));
        assertThat(signature.isValid(TIMESTAMP, sent, BODY)).isFalse();
    }

    @Test
    void isValidWhenTimestampFarAheadShouldReturnFalse() {
        Instant ahead = NOW.plus(Duration.ofMinutes(6));

        assertThat(signature.isValid(String.valueOf(ahead.getEpochSecond()), signature.sign(ahead, BODY), BODY))
                .isFalse();
    }

    @Test
    void isValidWhenHeadersMissingOrMalformedShouldReturnFalse() {
        String sent = signature.sign(NOW, BODY);

        assertThat(signature.isValid(null, sent, BODY)).isFalse();
        assertThat(signature.isValid(TIMESTAMP, null, BODY)).isFalse();
        assertThat(signature.isValid("yesterday", sent, BODY)).isFalse();
        assertThat(signature.isValid(TIMESTAMP, "not-hex", BODY)).isFalse();
        assertThat(signature.isValid(TIMESTAMP, sent.substring(2), BODY)).isFalse();
    }
}