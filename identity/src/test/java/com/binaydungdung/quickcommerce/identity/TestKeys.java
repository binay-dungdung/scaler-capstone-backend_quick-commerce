package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.identity.token.models.JwtSigningKey;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenDecoder;
import com.binaydungdung.quickcommerce.identity.token.services.JwtSigningKeys;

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

public final class TestKeys {

    public static final KeyPair RSA_2048 = generate(2048);

    /** The real value: a 15 minute access token plus the clock skew the decoder allows. */
    public static final Duration KEEP_AFTER_REPLACED = Duration.ofMinutes(15).plus(AccessTokenDecoder.CLOCK_SKEW);

    private TestKeys() {
    }

    public static KeyPair generate(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static JwtSigningKey signingKey(String keyId, KeyPair keyPair, Instant activeFrom) {
        return new JwtSigningKey(keyId, (RSAPrivateCrtKey) keyPair.getPrivate(), (RSAPublicKey) keyPair.getPublic(),
                activeFrom);
    }

    public static JwtSigningKeys onlyKey(String keyId, KeyPair keyPair, Clock clock) {
        return new JwtSigningKeys(List.of(signingKey(keyId, keyPair, null)), KEEP_AFTER_REPLACED, clock);
    }

    public static String pem(KeyPair keyPair) {
        String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(keyPair.getPrivate().getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
    }
}