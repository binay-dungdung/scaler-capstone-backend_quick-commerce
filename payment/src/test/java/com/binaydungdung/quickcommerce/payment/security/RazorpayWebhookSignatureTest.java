package com.binaydungdung.quickcommerce.payment.security;

import org.junit.jupiter.api.Test;

import static com.binaydungdung.quickcommerce.payment.TestPayments.RAZORPAY_WEBHOOK_SECRET;
import static org.assertj.core.api.Assertions.assertThat;

class RazorpayWebhookSignatureTest {

    private static final String BODY = """
            {"entity":"event","event":"payment.captured","payload":{"payment":{"entity":{"id":"pay_1"}}}}""";

    private final RazorpayWebhookSignature signature = new RazorpayWebhookSignature(RAZORPAY_WEBHOOK_SECRET);

    @Test
    void isValidWhenSignedWithSecretShouldReturnTrue() {
        String sent = signature.sign(BODY);

        assertThat(sent).hasSize(64).matches("[0-9a-f]+");
        assertThat(signature.isValid(sent, BODY)).isTrue();
        assertThat(signature.isValid(sent.toUpperCase(), BODY)).isTrue();
    }

    @Test
    void signShouldMatchRazorpayHmacSha256() {
        RazorpayWebhookSignature known = new RazorpayWebhookSignature("key");

        assertThat(known.sign("The quick brown fox jumps over the lazy dog"))
                .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }

    @Test
    void isValidWhenBodyChangedOrOtherSecretShouldReturnFalse() {
        RazorpayWebhookSignature someoneElse = new RazorpayWebhookSignature("another-secret-of-at-least-32-characters");

        assertThat(signature.isValid(signature.sign(BODY), BODY.replace("pay_1", "pay_2"))).isFalse();
        assertThat(signature.isValid(someoneElse.sign(BODY), BODY)).isFalse();
    }

    @Test
    void isValidWhenSignatureMissingOrMalformedShouldReturnFalse() {
        String sent = signature.sign(BODY);

        assertThat(signature.isValid(null, BODY)).isFalse();
        assertThat(signature.isValid(sent, null)).isFalse();
        assertThat(signature.isValid("not-hex", BODY)).isFalse();
        assertThat(signature.isValid(sent.substring(2), BODY)).isFalse();
    }
}