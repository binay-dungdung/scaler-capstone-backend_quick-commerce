package com.binaydungdung.quickcommerce;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicKeyApiTest extends ServerTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theKeySetIsOpenAndCacheableForAShortTime() throws Exception {
        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/jwk-set+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("max-age=900")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, not(containsString("no-store"))));
    }

    @Test
    void theKeySetAcceptsOnlyGet() throws Exception {
        mockMvc.perform(post("/.well-known/jwks.json")).andExpect(status().isUnauthorized());
    }

    @Test
    void theNextKeyIsPublishedNextToTheKeyThatSigns() throws Exception {
        JWKSet keySet = JWKSet.parse(mockMvc.perform(get("/.well-known/jwks.json"))
                .andReturn().getResponse().getContentAsString());

        assertThat(keySet.getKeys()).extracting(JWK::getKeyID).containsExactlyInAnyOrder(SIGNING_KEY_ID, NEXT_KEY_ID);
        assertThat(keySet.getKeys()).noneMatch(JWK::isPrivate);
    }

    @Test
    void anAccessTokenFromLoginIsCheckedByThePublishedKeyWithTheSameKeyId() throws Exception {
        String accessToken = JsonPath.read(mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                               {"email": "binay+api-keys@example.com", "password": "long-enough", "displayName": "Binay"}"""))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        JWKSet keySet = JWKSet.parse(mockMvc.perform(get("/.well-known/jwks.json"))
                .andReturn().getResponse().getContentAsString());

        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, new ImmutableJWKSet<>(keySet)));

        assertThat(processor.process(accessToken, null).getSubject()).isNotBlank();
        assertThat(SignedJWT.parse(accessToken).getHeader().getKeyID()).isEqualTo(SIGNING_KEY_ID);
    }
}