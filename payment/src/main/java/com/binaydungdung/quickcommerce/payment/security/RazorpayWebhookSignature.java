package com.binaydungdung.quickcommerce.payment.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Checks that a webhook request comes from Razorpay. Razorpay signs the exact body with HMAC-SHA256 and the webhook
 * secret typed in when the webhook was added in its dashboard, and sends the signature (hex) in X-Razorpay-Signature.
 * Unlike the simulated gateway it signs no timestamp, so a recorded request stays valid: what stops one being applied
 * twice is the event id check in the payment service, and a captured event for a payment that is already paid
 * changes nothing anyway. Signatures are compared in constant time.
 */
public class RazorpayWebhookSignature {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public RazorpayWebhookSignature(String secret) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public boolean isValid(String signature, String body) {
        if (signature == null || body == null) {
            return false;
        }
        byte[] given;
        try {
            given = HexFormat.of().parseHex(signature.strip().toLowerCase());
        } catch (IllegalArgumentException malformed) {
            return false;
        }
        return MessageDigest.isEqual(mac(body), given);
    }

    /** The signature Razorpay would send with this body. */
    public String sign(String body) {
        return HexFormat.of().formatHex(mac(body));
    }

    private byte[] mac(String body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}