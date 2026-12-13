package com.binaydungdung.quickcommerce.identity.token.models;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

/**
 * One RSA key pair and the time it starts signing new tokens. A key without a start time signs from the start.
 */
public record JwtSigningKey(String keyId, RSAPrivateCrtKey privateKey, RSAPublicKey publicKey, Instant activeFrom) {

    static final int MIN_KEY_BITS = 2048;

    private static final String PEM_HEADER = "-----BEGIN PRIVATE KEY-----";
    private static final String PEM_FOOTER = "-----END PRIVATE KEY-----";

    public JwtSigningKey {
        Objects.requireNonNull(keyId, "keyId must not be null");
        Objects.requireNonNull(privateKey, "privateKey must not be null");
        Objects.requireNonNull(publicKey, "publicKey must not be null");
        activeFrom = activeFrom == null ? Instant.EPOCH : activeFrom;
    }

    public static JwtSigningKey fromPem(String keyId, String pkcs8Pem, Instant activeFrom) {
        RSAPrivateCrtKey privateKey = parsePrivateKey(pkcs8Pem);
        if (privateKey.getModulus().bitLength() < MIN_KEY_BITS) {
            throw new IllegalArgumentException("JWT private key must be at least " + MIN_KEY_BITS + " bits");
        }
        return new JwtSigningKey(keyId, privateKey, publicKeyOf(privateKey), activeFrom);
    }

    private static RSAPrivateCrtKey parsePrivateKey(String pem) {
        if (pem == null || !pem.contains(PEM_HEADER) || !pem.contains(PEM_FOOTER)) {
            throw new IllegalArgumentException("JWT private key must be a PKCS#8 PEM starting with " + PEM_HEADER);
        }
        String base64 = pem.replace(PEM_HEADER, "").replace(PEM_FOOTER, "").replaceAll("\\s", "");
        PrivateKey key;
        try {
            key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalArgumentException("JWT private key is not a valid RSA PKCS#8 key", e);
        }
        if (key instanceof RSAPrivateCrtKey crtKey) {
            return crtKey;
        }
        throw new IllegalArgumentException("JWT private key must include its public exponent (CRT form)");
    }

    private static RSAPublicKey publicKeyOf(RSAPrivateCrtKey privateKey) {
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("RSA is not available", e);
        }
    }

    @Override
    public String toString() {
        return "JwtSigningKey[keyId=" + keyId + ", bits=" + privateKey.getModulus().bitLength()
                + ", activeFrom=" + activeFrom + "]";
    }
}