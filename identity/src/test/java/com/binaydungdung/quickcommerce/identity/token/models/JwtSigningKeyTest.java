package com.binaydungdung.quickcommerce.identity.token.models;

import com.binaydungdung.quickcommerce.identity.TestKeys;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSigningKeyTest {

    @Test
    void fromPemShouldDerivePublicKey() {
        JwtSigningKey key = JwtSigningKey.fromPem("key-1", TestKeys.pem(TestKeys.RSA_2048), null);

        assertThat(key.publicKey()).isEqualTo(TestKeys.RSA_2048.getPublic());
        assertThat(key.keyId()).isEqualTo("key-1");
    }

    @Test
    void fromPemWhenNoStartTimeShouldSignFromStart() {
        JwtSigningKey always = JwtSigningKey.fromPem("key-1", TestKeys.pem(TestKeys.RSA_2048), null);
        JwtSigningKey later = JwtSigningKey.fromPem("key-2", TestKeys.pem(TestKeys.RSA_2048),
                Instant.parse("2026-12-01T00:00:00Z"));

        assertThat(always.activeFrom()).isEqualTo(Instant.EPOCH);
        assertThat(later.activeFrom()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    }

    @Test
    void fromPemWhenKeyIsShorterThan2048BitsShouldThrowException() {
        String weak = TestKeys.pem(TestKeys.generate(1024));

        assertThatThrownBy(() -> JwtSigningKey.fromPem("key-1", weak, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2048 bits");
    }

    @Test
    void fromPemWhenTextIsNotPkcs8PemShouldThrowException() {
        assertThatThrownBy(() -> JwtSigningKey.fromPem("key-1", "not-a-key", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PKCS#8 PEM");
    }

    @Test
    void fromPemWhenKeyBodyIsCorruptShouldThrowException() {
        String corrupt = "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----";

        assertThatThrownBy(() -> JwtSigningKey.fromPem("key-1", corrupt, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a valid RSA PKCS#8 key");
    }

    @Test
    void toStringShouldNeverPrintKeyMaterial() {
        JwtSigningKey key = JwtSigningKey.fromPem("key-1", TestKeys.pem(TestKeys.RSA_2048), null);

        assertThat(key.toString()).isEqualTo("JwtSigningKey[keyId=key-1, bits=2048, activeFrom=1970-01-01T00:00:00Z]");
    }
}