package com.binaydungdung.quickcommerce.identity.otp.services;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Makes six digit codes and the hashes stored for them. A plain SHA-256 of a six digit code is no protection, since
 * trying all million codes takes a second, so the hash is an HMAC-SHA256 keyed with a secret that is not in the
 * database. The code's id goes into the hash too, so the same code sent twice gets two different hashes.
 */
public final class OtpHasher {

    static final int CODE_DIGITS = 6;
    private static final int CODE_RANGE = 1_000_000;
    private static final String ALGORITHM = "HmacSHA256";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    public OtpHasher(String secret) {
        Objects.requireNonNull(secret, "secret must not be null");
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /** Six random digits, leading zeros kept, such as 041977. */
    public static String newCode() {
        return "%06d".formatted(RANDOM.nextInt(CODE_RANGE));
    }

    /** 64 lowercase hex characters. */
    public String hash(UUID codeId, String code) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal((codeId + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    /** Compares in constant time, so how long a wrong code takes says nothing about how close it was. */
    public boolean matches(UUID codeId, String code, String storedHash) {
        if (code == null || code.length() != CODE_DIGITS || !code.chars().allMatch(Character::isDigit)) {
            return false;
        }
        return MessageDigest.isEqual(hash(codeId, code).getBytes(StandardCharsets.US_ASCII),
                storedHash.getBytes(StandardCharsets.US_ASCII));
    }
}
