package com.binaydungdung.quickcommerce;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Starts one Postgres container, one Redis container and one app context, shared by every server test class. Every
 * MockMvc request comes from 127.0.0.1, so the per-IP limits for register and login are raised here; per-email limits
 * and the refresh limit keep their real values. The app runs mid-rotation: {@link #SIGNING_KEY_ID} signs, and
 * {@link #NEXT_KEY_ID} is published but starts signing only in 2100.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "identity.password.bcrypt-strength=10",
    "identity.rate-limit.register-per-ip.requests=1000",
    "identity.rate-limit.login-per-ip.requests=1000"
})
abstract class ServerTestBase {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
    static final String SIGNING_KEY_ID = "test-key-1";
    static final String NEXT_KEY_ID = "test-key-2";

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("identity.jwt.signing-keys[0].key-id", () -> SIGNING_KEY_ID);
        registry.add("identity.jwt.signing-keys[0].private-key", ServerTestBase::newPrivateKeyPem);
        registry.add("identity.jwt.signing-keys[1].key-id", () -> NEXT_KEY_ID);
        registry.add("identity.jwt.signing-keys[1].private-key", ServerTestBase::newPrivateKeyPem);
        registry.add("identity.jwt.signing-keys[1].active-from", () -> "2100-01-01T00:00:00Z");
    }

    private static String newPrivateKeyPem() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'})
                    .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
            return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}