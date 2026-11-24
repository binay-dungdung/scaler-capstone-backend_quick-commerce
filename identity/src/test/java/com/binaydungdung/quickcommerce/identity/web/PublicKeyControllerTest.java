package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.security.JwtProperties;
import com.binaydungdung.quickcommerce.identity.security.JwtSigningKey;
import com.binaydungdung.quickcommerce.identity.security.JwtTokenIssuer;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicKeyControllerTest {

    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");
    private static final KeyPair KEY_PAIR = newKeyPair();
    private static final JwtSigningKey SIGNING_KEY = new JwtSigningKey("2026-11-key-1",
            (RSAPrivateCrtKey) KEY_PAIR.getPrivate(), (RSAPublicKey) KEY_PAIR.getPublic());

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new PublicKeyController(SIGNING_KEY)).build();

    @Test
    void publishesThePublicKeyWithItsIdAlgorithmAndUse() throws Exception {
        RSAPublicKey publicKey = SIGNING_KEY.publicKey();

        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/jwk-set+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=900, public"))
                .andExpect(jsonPath("$.keys", hasSize(1)))
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].kid").value("2026-11-key-1"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].use").value("sig"))
                .andExpect(jsonPath("$.keys[0].n").value(Base64URL.encode(publicKey.getModulus()).toString()))
                .andExpect(jsonPath("$.keys[0].e").value(Base64URL.encode(publicKey.getPublicExponent()).toString()));
    }

    @Test
    void neverPublishesAnyPartOfThePrivateKey() throws Exception {
        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist())
                .andExpect(jsonPath("$.keys[0].q").doesNotExist())
                .andExpect(jsonPath("$.keys[0].dp").doesNotExist())
                .andExpect(jsonPath("$.keys[0].dq").doesNotExist())
                .andExpect(jsonPath("$.keys[0].qi").doesNotExist());
    }

    @Test
    void aTokenWeIssueCanBeCheckedWithOnlyThePublishedKeySet() throws Exception {
        String body = mockMvc.perform(get("/.well-known/jwks.json")).andReturn().getResponse().getContentAsString();
        Account account = Account.register("binay@example.com", new PasswordHash("$2a$10$hash"), "Binay", NOW);
        String token = issuer().issueAccessToken(account, SessionId.newId()).token();

        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256,
                new ImmutableJWKSet<>(JWKSet.parse(body))));
        processor.setJWTClaimsSetVerifier((claims, context) -> { });
        JWTClaimsSet claims = processor.process(token, null);

        assertThat(claims.getSubject()).isEqualTo(account.getId().toString());
    }

    private static JwtTokenIssuer issuer() {
        JwtProperties properties = new JwtProperties("https://auth.binaydungdung.test", "quick-commerce-api",
                SIGNING_KEY.keyId(), "unused-here", Duration.ofMinutes(15), Duration.ofDays(30));
        return new JwtTokenIssuer(properties, SIGNING_KEY, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static KeyPair newKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}