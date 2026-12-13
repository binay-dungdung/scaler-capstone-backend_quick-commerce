package com.binaydungdung.quickcommerce.identity.token.controllers;

import com.binaydungdung.quickcommerce.identity.token.services.JwtSigningKeys;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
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
@Tag(name = "Public keys", description = "Keys that other services use to check our access tokens")
public class PublicKeyController {

    public static final String PATH = "/.well-known/jwks.json";
    static final MediaType JWK_SET = MediaType.parseMediaType("application/jwk-set+json");
    static final Duration CACHE_FOR = JwtSigningKeys.KEY_SET_CACHE_TIME;

    private final JwtSigningKeys signingKeys;

    public PublicKeyController(JwtSigningKeys signingKeys) {
        this.signingKeys = signingKeys;
    }

    @GetMapping(PATH)
    @Operation(summary = "Get the public keys that check access tokens",
        description = """
            A JSON Web Key Set (RFC 7517). Pick the key whose kid matches the token's kid header. During \
            a key rotation the set holds two keys. Fetch the set again when a token has a kid you do not \
            have.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "The public key set",
        headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "public, max-age=900",
            schema = @Schema(type = "string")),
        content = @Content(mediaType = "application/jwk-set+json",
            schema = @Schema(type = "object", requiredProperties = "keys")))
    public ResponseEntity<Map<String, Object>> keySet() {
        return ResponseEntity.ok()
                .contentType(JWK_SET)
                .cacheControl(CacheControl.maxAge(CACHE_FOR).cachePublic())
                .body(signingKeys.publicKeySet().toJSONObject(true));
    }
}