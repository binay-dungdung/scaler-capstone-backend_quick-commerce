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
import java.util.HexFormat;

/**
 * Checks that a webhook request comes from the simulated gateway. The gateway signs "timestamp.body" with HMAC-SHA256
 * and the secret we share with it, and sends the timestamp (Unix seconds) and the signature (hex) in headers. A request
 * is accepted only when the signature matches and the timestamp is within the tolerance of our clock, so a request that
 * someone recorded cannot be sent again later. Signatures are compared in constant time.
 */
public class SimulatedWebhookSignature {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;
    private final Duration tolerance;
    private final Clock clock;

    public SimulatedWebhookSignature(String secret, Duration tolerance, Clock clock) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
        this.tolerance = tolerance;
        this.clock = clock;
    }

    public boolean isValid(String timestamp, String signature, String body) {
        if (timestamp == null || signature == null || body == null) {
            return false;
        }
        long seconds;
        byte[] given;
        try {
            seconds = Long.parseLong(timestamp.strip());
            given = HexFormat.of().parseHex(signature.strip().toLowerCase());
        } catch (IllegalArgumentException malformed) {
            return false;
        }
        Duration age = Duration.between(Instant.ofEpochSecond(seconds), clock.instant()).abs();
        if (age.compareTo(tolerance) > 0) {
            return false;
        }
        return MessageDigest.isEqual(mac(seconds + "." + body), given);
    }

    /** The signature the gateway would send with this body at this time. */
    public String sign(Instant timestamp, String body) {
        return HexFormat.of().formatHex(mac(timestamp.getEpochSecond() + "." + body));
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