package com.binaydungdung.quickcommerce.storenetwork;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Store endpoints through the whole app: security rules, error bodies and the real database. The stores are open all
 * day, so the answers do not depend on when the test runs. Each test uses its own place, far from the others, because
 * every server test shares one database.
 */
class StoreApiTest extends ServerTestBase {

    private static final RequestPostProcessor PLATFORM_ADMIN = user("binay").roles("PLATFORM_ADMIN");

    @Autowired
    private MockMvc mockMvc;

    @Test
    void addDarkStoreShouldServeItsAreaToAnyone() throws Exception {
        MvcResult added = mockMvc.perform(addStore("Jayanagar", 12.9250, 77.5938).with(PLATFORM_ADMIN))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        String storeId = JsonPath.read(added.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get(added.getResponse().getHeader(HttpHeaders.LOCATION)).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(storeId))
                .andExpect(jsonPath("$.openingHours.length()").value(7));

        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.9300").param("longitude", "77.5938"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(true))
                .andExpect(jsonPath("$.storeId").value(storeId))
                .andExpect(jsonPath("$.distanceMeters").value(556));
    }

    @Test
    void findServingStoreWhenNoStoreCoversShouldReturnNotServiceable() throws Exception {
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "-33.8688").param("longitude", "151.2093"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_SERVICEABLE"));
    }

    @Test
    void adminStoreEndpointsWhenNotPlatformAdminShouldReturn403() throws Exception {
        mockMvc.perform(addStore("Hebbal", 13.0358, 77.5970))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mockMvc.perform(addStore("Hebbal", 13.0358, 77.5970).with(user("binay").roles("CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(addStore("Hebbal", 13.0358, 77.5970).with(user("binay").roles("STORE_OPERATOR")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/stores/8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11")
                        .with(user("binay").roles("CUSTOMER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "13.0358").param("longitude", "77.5970"))
                .andExpect(jsonPath("$.serviceable").value(false));
    }

    @Test
    void getDarkStoreWhenUnknownShouldReturn404() throws Exception {
        mockMvc.perform(get("/api/v1/admin/stores/8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11").with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
    }

    @Test
    void addDarkStoreWhenFieldsAreInvalidShouldListMessages() throws Exception {
        mockMvc.perform(post("/api/v1/admin/stores").with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(storeJson("Whitefield", 12.9698, 77.7500)
                                .replace("\"serviceRadiusMeters\": 3000", "\"serviceRadiusMeters\": 20000")
                                .replace("\"day\": \"TUESDAY\"", "\"day\": \"MONDAY\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("openingHours"))
                .andExpect(jsonPath("$.errors[0].message").value("must name each day at most once"))
                .andExpect(jsonPath("$.errors[1].field").value("serviceRadiusMeters"));
    }

    @Test
    void addDarkStoreWhenTimeZoneIsUnknownShouldReturnMalformedRequest() throws Exception {
        mockMvc.perform(post("/api/v1/admin/stores").with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(storeJson("Whitefield", 12.9698, 77.7500).replace("Asia/Kolkata", "Asia/Nowhere")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void findServingStoreWhenCoordinateNotNumberShouldRefuseWithoutEchoingIt() throws Exception {
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "abc").param("longitude", "77.5938"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("latitude"))
                .andExpect(jsonPath("$.errors[0].message").value("has an invalid format"));
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.9300"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("longitude"))
                .andExpect(jsonPath("$.errors[0].message").value("must not be null"));
    }

    private static MockHttpServletRequestBuilder addStore(String name, double latitude, double longitude) {
        return post("/api/v1/admin/stores")
                .contentType(MediaType.APPLICATION_JSON)
                .content(storeJson(name, latitude, longitude));
    }

    private static String storeJson(String name, double latitude, double longitude) {
        StringBuilder hours = new StringBuilder();
        for (String day : new String[]{"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"}) {
            hours.append(hours.isEmpty() ? "" : ", ")
                    .append("{\"day\": \"%s\", \"opensAt\": \"00:00\", \"closesAt\": \"00:00\"}".formatted(day));
        }
        return """
                {
                  "name": "%s",
                  "address": "%s Main Road, Bengaluru",
                  "latitude": %s,
                  "longitude": %s,
                  "serviceRadiusMeters": 3000,
                  "timeZone": "Asia/Kolkata",
                  "openingHours": [%s]
                }""".formatted(name, name, latitude, longitude, hours);
    }
}