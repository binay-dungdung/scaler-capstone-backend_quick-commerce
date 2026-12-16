package com.binaydungdung.quickcommerce.configs;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A browser app on another origin calling the API, with the origin that ServerTestBase allows. */
class CorsApiTest extends ServerTestBase {

    private static final String OTHER_ORIGIN = "https://binaydungdung.example";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflightWhenOriginIsAllowedShouldAllowTokenAndLastEventIdWithoutCredentials() throws Exception {
        mockMvc.perform(options("/api/v1/orders/{orderId}/updates", UUID.randomUUID())
                        .header(HttpHeaders.ORIGIN, WEB_APP_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,last-event-id"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_APP_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET,POST,PUT,DELETE"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "authorization, last-event-id"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "3600"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @Test
    void preflightWhenOriginIsNotAllowedShouldReturn403() throws Exception {
        mockMvc.perform(options("/api/v1/orders")
                        .header(HttpHeaders.ORIGIN, OTHER_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void preflightWhenHeaderIsNotAllowedShouldReturn403() throws Exception {
        mockMvc.perform(options("/api/v1/orders")
                        .header(HttpHeaders.ORIGIN, WEB_APP_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "x-debug"))
                .andExpect(status().isForbidden());
    }

    @Test
    void requestWhenOriginIsAllowedShouldExposeRetryAfterAndLocation() throws Exception {
        mockMvc.perform(get("/api/v1/categories").header(HttpHeaders.ORIGIN, WEB_APP_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_APP_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "Location, Retry-After"))
                .andExpect(header().string(HttpHeaders.VARY, containsString("Origin")));
    }

    @Test
    void requestWhenTokenIsMissingShouldReturn401ThatTheAppCanRead() throws Exception {
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.ORIGIN, WEB_APP_ORIGIN))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_APP_ORIGIN));
    }

    @Test
    void requestWhenOriginIsNotAllowedShouldReturn403WithoutCorsHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/categories").header(HttpHeaders.ORIGIN, OTHER_ORIGIN))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void requestWhenPathIsNotApiShouldGetNoCorsHeaders() throws Exception {
        mockMvc.perform(get("/.well-known/jwks.json").header(HttpHeaders.ORIGIN, WEB_APP_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys").isArray())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
