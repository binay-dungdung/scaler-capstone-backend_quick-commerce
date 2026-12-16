package com.binaydungdung.quickcommerce.shared.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApiCorsConfigurationTest {

    private final ApiCorsConfiguration configuration = new ApiCorsConfiguration();

    @Test
    void corsConfigurationSourceWhenNoOriginIsAllowedShouldHaveNoRules() {
        CorsConfigurationSource source = configuration.corsConfigurationSource(new CorsProperties(null, null));

        assertThat(source.getCorsConfiguration(request("/api/v1/orders"))).isNull();
    }

    @Test
    void corsConfigurationSourceWhenOriginIsAllowedShouldAllowItOnApiPathsWithoutCredentials() {
        CorsConfigurationSource source = configuration.corsConfigurationSource(
                new CorsProperties(List.of("http://localhost:5173"), Duration.ofMinutes(10)));

        CorsConfiguration api = source.getCorsConfiguration(request("/api/v1/orders/2b9d4c61/updates"));

        assertThat(api).isNotNull();
        assertThat(api.getAllowedOrigins()).containsExactly("http://localhost:5173");
        assertThat(api.getAllowedMethods()).containsExactly("GET", "POST", "PUT", "DELETE");
        assertThat(api.getAllowedHeaders())
                .containsExactly("Authorization", "Content-Type", "Accept", "Last-Event-ID");
        assertThat(api.getExposedHeaders()).containsExactly("Location", "Retry-After");
        assertThat(api.getAllowCredentials()).isFalse();
        assertThat(api.getMaxAge()).isEqualTo(600);
        assertThat(api.checkOrigin("http://localhost:5173")).isEqualTo("http://localhost:5173");
        assertThat(api.checkOrigin("https://binaydungdung.example")).isNull();
    }

    @Test
    void corsConfigurationSourceWhenPathIsNotApiShouldHaveNoRules() {
        CorsConfigurationSource source = configuration.corsConfigurationSource(
                new CorsProperties(List.of("http://localhost:5173"), null));

        assertThat(source.getCorsConfiguration(request("/.well-known/jwks.json"))).isNull();
        assertThat(source.getCorsConfiguration(request("/actuator/health"))).isNull();
    }

    private static MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        return request;
    }
}
