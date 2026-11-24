package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.security.JwtSigningKey;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;

/**
 * Publishes the public half of the access token signing key as a JSON Web Key Set (RFC 7517), so another
 * service or an API gateway can check our tokens without calling us on every request. The private key never
 * leaves this process. The response may be cached for a short time; a client that sees a token with a key id
 * it does not know should fetch the set again.
 */
@RestController
public class PublicKeyController {

    public static final String PATH = "/.well-known/jwks.json";
    static final MediaType JWK_SET = MediaType.parseMediaType("application/jwk-set+json");
    static final Duration CACHE_FOR = Duration.ofMinutes(15);

    private final Map<String, Object> keySet;

    public PublicKeyController(JwtSigningKey signingKey) {
        RSAKey publicKey = new RSAKey.Builder(signingKey.publicKey())
                .keyID(signingKey.keyId())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        this.keySet = new JWKSet(publicKey).toJSONObject(true);
    }

    @GetMapping(PATH)
    public ResponseEntity<Map<String, Object>> keySet() {
        return ResponseEntity.ok()
                .contentType(JWK_SET)
                .cacheControl(CacheControl.maxAge(CACHE_FOR).cachePublic())
                .body(keySet);
    }
}