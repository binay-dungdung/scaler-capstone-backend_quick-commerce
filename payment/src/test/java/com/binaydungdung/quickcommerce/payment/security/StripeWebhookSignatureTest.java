package com.binaydungdung.quickcommerce.payment.security;

import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.STRIPE_WEBHOOK_SECRET;
import static org.assertj.core.api.Assertions.assertThat;

class StripeWebhookSignatureTest {

    private static final String BODY = """
            {"id":"evt_1","type":"payment_intent.succeeded","data":{"object":{"id":"pi_1"}}}""";

    private final MovableClock clock = new MovableClock(NOW);
    private final StripeWebhookSignature signature =
            new StripeWebhookSignature(STRIPE_WEBHOOK_SECRET, Duration.ofMinutes(5), clock);

    @Test
    void isValidWhenSignedJustNowShouldReturnTrue() {
        String header = signature.sign(NOW, BODY);

        assertThat(header).matches("t=" + NOW.getEpochSecond() + ",v1=[0-9a-f]{64}");
        assertThat(signature.isValid(header, BODY)).isTrue();
    }

    /** The expected value was worked out apart from this code: printf '1492774577.{}' | openssl dgst -sha256 -hmac. */
    @Test
    void signShouldBeHmacOfTimestampDotBodyWithWholeSecret() {
        Instant sent = Instant.ofEpochSecond(1492774577);
        StripeWebhookSignature stripes =
                new StripeWebhookSignature("whsec_test_secret", Duration.ofMinutes(5), new MovableClock(sent));
        String header = "t=1492774577,v1=53140ab8fa70c511cc40d5c9198af7dde7bbaee877038c056d8250c3bd3b2e11";

        assertThat(stripes.sign(sent, "{}")).isEqualTo(header);
        assertThat(stripes.isValid(header, "{}")).isTrue();
    }

    @Test
    void isValidWhenAnyOfSeveralV1SignaturesMatchesShouldReturnTrue() {
        String ours = signature.sign(NOW, BODY).substring(("t=" + NOW.getEpochSecond() + ",").length());
        StripeWebhookSignature old =
                new StripeWebhookSignature("whsec_the-old-secret-of-at-least-32-chars", Duration.ofMinutes(5), clock);
        String theirs = old.sign(NOW, BODY).substring(("t=" + NOW.getEpochSecond() + ",").length());

        assertThat(signature.isValid("t=" + NOW.getEpochSecond() + "," + theirs + "," + ours, BODY)).isTrue();
        assertThat(signature.isValid("t=" + NOW.getEpochSecond() + "," + theirs, BODY)).isFalse();
    }

    @Test
    void isValidWhenBodyOrTimestampChangedOrOnlyV0ShouldReturnFalse() {
        String header = signature.sign(NOW, BODY);
        String hex = header.substring(header.indexOf("v1=") + 3);

        assertThat(signature.isValid(header, BODY.replace("pi_1", "pi_2"))).isFalse();
        assertThat(signature.isValid("t=" + (NOW.getEpochSecond() - 1) + ",v1=" + hex, BODY)).isFalse();
        assertThat(signature.isValid("t=" + NOW.getEpochSecond() + ",v0=" + hex, BODY)).isFalse();
    }

    @Test
    void isValidWhenTimestampIsOldShouldReturnFalse() {
        String header = signature.sign(NOW, BODY);

        clock.moveBy(Duration.ofMinutes(5));
        assertThat(signature.isValid(header, BODY)).isTrue();
        clock.moveBy(Duration.ofSeconds(1));
        assertThat(signature.isValid(header, BODY)).isFalse();
    }

    @Test
    void isValidWhenTimestampFarAheadShouldReturnFalse() {
        assertThat(signature.isValid(signature.sign(NOW.plus(Duration.ofMinutes(6)), BODY), BODY)).isFalse();
    }

    @Test
    void isValidWhenHeadersMissingOrMalformedShouldReturnFalse() {
        String header = signature.sign(NOW, BODY);
        String hex = header.substring(header.indexOf("v1=") + 3);

        assertThat(signature.isValid(null, BODY)).isFalse();
        assertThat(signature.isValid("", BODY)).isFalse();
        assertThat(signature.isValid("v1=" + hex, BODY)).isFalse();
        assertThat(signature.isValid("t=" + NOW.getEpochSecond(), BODY)).isFalse();
        assertThat(signature.isValid("t=yesterday,v1=" + hex, BODY)).isFalse();
        assertThat(signature.isValid("t=" + NOW.getEpochSecond() + ",v1=not-hex", BODY)).isFalse();
        assertThat(signature.isValid(header, null)).isFalse();
    }
}
