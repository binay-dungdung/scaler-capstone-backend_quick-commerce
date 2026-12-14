package com.binaydungdung.quickcommerce.identity.testing;

import com.binaydungdung.quickcommerce.identity.login.services.SessionStatusCache;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * A stand-in for the identity server, for the tests of the other servers: one RSA key whose public half is served as a
 * key set on a local port, and access tokens signed with it as the identity server signs them. A session is marked
 * active or ended in Redis, where the other servers' session check looks first, so a test needs no account or session
 * rows.
 */
public final class TestAccessTokens {

    public static final String ISSUER = "https://auth.binaydungdung.test";
    public static final String AUDIENCE = "quick-commerce-api";
    public static final String KEY_ID = "test-key-1";

    private static final RSAKey KEY = newKey();
    private static final HttpServer KEY_SET = serveKeySet();

    private TestAccessTokens() {
    }

    public static String keySetUri() {
        return "http://127.0.0.1:" + KEY_SET.getAddress().getPort() + "/.well-known/jwks.json";
    }

    /** Points the server's token check at the key set. */
    public static void register(DynamicPropertyRegistry registry) {
        registry.add("identity.token-check.key-set-uri", TestAccessTokens::keySetUri);
        registry.add("identity.token-check.issuer", () -> ISSUER);
        registry.add("identity.token-check.audience", () -> AUDIENCE);
    }

    /** An access token for the account and session with the roles, valid for 15 minutes from now. */
    public static String token(UUID accountId, UUID sessionId, String... roles) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(accountId.toString())
                .claim("sid", sessionId.toString())
                .claim("roles", List.of(roles))
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(15))))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
        try {
            jwt.sign(new RSASSASigner(KEY));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return jwt.serialize();
    }

    /** A new session that the session check finds active. */
    public static UUID activeSession(StringRedisTemplate redis) {
        UUID sessionId = UUID.randomUUID();
        cache(redis).rememberActive(sessionId);
        return sessionId;
    }

    /** Ends the session, as a logout on the identity server does. */
    public static void endSession(StringRedisTemplate redis, UUID sessionId) {
        cache(redis).rememberEnded(sessionId);
    }

    private static SessionStatusCache cache(StringRedisTemplate redis) {
        return new SessionStatusCache(redis, Duration.ofMinutes(1), Duration.ofMinutes(16), Duration.ofSeconds(5),
                Clock.systemUTC());
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer serveKeySet() {
        byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/.well-known/jwks.json", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/jwk-set+json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.setExecutor(null);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
