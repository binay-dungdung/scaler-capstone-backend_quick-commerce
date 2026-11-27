package com.binaydungdung.quickcommerce.identity.security;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

final class TestKeys {

    static final KeyPair RSA_2048 = generate(2048);

    /** The real value: a 15 minute access token plus the clock skew the decoder allows. */
    static final Duration KEEP_AFTER_REPLACED = Duration.ofMinutes(15).plus(AccessTokenDecoder.CLOCK_SKEW);

    private TestKeys() {
    }

    static KeyPair generate(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static JwtSigningKey signingKey(String keyId, KeyPair keyPair, Instant activeFrom) {
        return new JwtSigningKey(keyId, (RSAPrivateCrtKey) keyPair.getPrivate(), (RSAPublicKey) keyPair.getPublic(),
                activeFrom);
    }

    static JwtSigningKeys onlyKey(String keyId, KeyPair keyPair, Clock clock) {
        return new JwtSigningKeys(List.of(signingKey(keyId, keyPair, null)), KEEP_AFTER_REPLACED, clock);
    }

    static String pem(KeyPair keyPair) {
        String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(keyPair.getPrivate().getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
    }
}