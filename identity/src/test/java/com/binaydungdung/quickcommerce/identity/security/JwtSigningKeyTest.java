package com.binaydungdung.quickcommerce.identity.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSigningKeyTest {

    @Test
    void publicKeyIsDerivedFromThePrivateKey() {
        JwtSigningKey key = JwtSigningKey.fromPem("key-1", TestKeys.pem(TestKeys.RSA_2048));

        assertThat(key.publicKey()).isEqualTo(TestKeys.RSA_2048.getPublic());
        assertThat(key.keyId()).isEqualTo("key-1");
    }

    @Test
    void keyShorterThan2048BitsIsRejected() {
        String weak = TestKeys.pem(TestKeys.generate(1024));

        assertThatThrownBy(() -> JwtSigningKey.fromPem("key-1", weak))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2048 bits");
    }

    @Test
    void textThatIsNotAPkcs8PemIsRejected() {
        assertThatThrownBy(() -> JwtSigningKey.fromPem("key-1", "not-a-key"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PKCS#8 PEM");
    }

    @Test
    void corruptKeyBodyIsRejected() {
        String corrupt = "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----";

        assertThatThrownBy(() -> JwtSigningKey.fromPem("key-1", corrupt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a valid RSA PKCS#8 key");
    }

    @Test
    void toStringNeverPrintsKeyMaterial() {
        JwtSigningKey key = JwtSigningKey.fromPem("key-1", TestKeys.pem(TestKeys.RSA_2048));

        assertThat(key.toString()).isEqualTo("JwtSigningKey[keyId=key-1, bits=2048]");
    }
}