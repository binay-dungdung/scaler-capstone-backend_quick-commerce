package com.binaydungdung.quickcommerce.payment.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Checks that a webhook request comes from Stripe. Stripe signs "timestamp.body" with HMAC-SHA256 and the webhook's
 * signing secret (whsec_...), and sends both in one Stripe-Signature header, such as "t=1765000000,v1=5257a8...". While
 * the secret is being rolled, the header carries one v1 signature for each secret, so the request is accepted when any
 * of them matches. Other schemes, such as v0 which Stripe sends only in test mode, are not trusted. A request whose
 * timestamp is further than the tolerance from our clock is refused, so that a recorded request cannot be sent again
 * later. Signatures are compared in constant time.
 */
public class StripeWebhookSignature {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String TIMESTAMP = "t";
    private static final String SCHEME = "v1";

    private final SecretKeySpec key;
    private final Duration tolerance;
    private final Clock clock;

    public StripeWebhookSignature(String secret, Duration tolerance, Clock clock) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
        this.tolerance = tolerance;
        this.clock = clock;
    }

    public boolean isValid(String header, String body) {
        if (header == null || body == null) {
            return false;
        }
        Long seconds = null;
        List<byte[]> signatures = new ArrayList<>();
        for (String part : header.split(",")) {
            int equals = part.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String name = part.substring(0, equals).strip();
            String value = part.substring(equals + 1).strip();
            try {
                if (TIMESTAMP.equals(name) && seconds == null) {
                    seconds = Long.parseLong(value);
                } else if (SCHEME.equals(name)) {
                    signatures.add(HexFormat.of().parseHex(value.toLowerCase()));
                }
            } catch (IllegalArgumentException malformed) {
                return false;
            }
        }
        if (seconds == null || signatures.isEmpty()) {
            return false;
        }
        Duration age = Duration.between(Instant.ofEpochSecond(seconds), clock.instant()).abs();
        if (age.compareTo(tolerance) > 0) {
            return false;
        }
        byte[] expected = mac(seconds + "." + body);
        boolean matched = false;
        for (byte[] signature : signatures) {
            matched |= MessageDigest.isEqual(expected, signature);
        }
        return matched;
    }

    /** The Stripe-Signature header Stripe would send with this body at this time. */
    public String sign(Instant timestamp, String body) {
        long seconds = timestamp.getEpochSecond();
        return TIMESTAMP + "=" + seconds + "," + SCHEME + "=" + HexFormat.of().formatHex(mac(seconds + "." + body));
    }

    private byte[] mac(String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
