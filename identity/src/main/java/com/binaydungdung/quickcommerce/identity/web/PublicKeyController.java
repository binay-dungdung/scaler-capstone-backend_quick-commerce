package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.security.JwtSigningKey;
import com.binaydungdung.quickcommerce.identity.security.JwtSigningKeys;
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
 * Publishes the public halves of the access token signing keys as a JSON Web Key Set (RFC 7517), so another
 * service or an API gateway can check our tokens without calling us on every request. The private keys never
 * leave this process. During a key rotation the set holds more than one key: the next key before it starts
 * signing, and the previous one until its tokens have expired. The response may be cached for a short time; a
 * client that sees a token with a key id it does not know should fetch the set again.
 */
@RestController
public class PublicKeyController {

    public static final String PATH = "/.well-known/jwks.json";
    static final MediaType JWK_SET = MediaType.parseMediaType("application/jwk-set+json");
    static final Duration CACHE_FOR = JwtSigningKeys.KEY_SET_CACHE_TIME;

    private final JwtSigningKeys signingKeys;

    public PublicKeyController(JwtSigningKeys signingKeys) {
        this.signingKeys = signingKeys;
    }

    @GetMapping(PATH)
    public ResponseEntity<Map<String, Object>> keySet() {
        return ResponseEntity.ok()
                .contentType(JWK_SET)
                .cacheControl(CacheControl.maxAge(CACHE_FOR).cachePublic())
                .body(signingKeys.publicKeySet().toJSONObject(true));
    }
}