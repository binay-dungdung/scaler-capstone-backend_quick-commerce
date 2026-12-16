package com.binaydungdung.quickcommerce.shared.web;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Cross-origin rules for the API paths, which each server's security rules turn on with cors(). Callers send a bearer
 * token, never cookies, so credentials stay off and an allowed origin gets no more than any script with a token. A
 * preflight is answered before the token is checked, and errors such as a 401 carry the same headers, so the app can
 * read them. Last-Event-ID is allowed for the live update streams, and Location and Retry-After are exposed because
 * the app reads them after a create and a 429 or 503.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CorsProperties.class)
public class ApiCorsConfiguration {

    static final String API_PATHS = "/api/**";
    static final String LAST_EVENT_ID = "Last-Event-ID";

    @Bean
    CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (properties.allowedOrigins().isEmpty()) {
            return source;
        }
        CorsConfiguration api = new CorsConfiguration();
        api.setAllowedOrigins(properties.allowedOrigins());
        api.setAllowedMethods(List.of(HttpMethod.GET.name(), HttpMethod.POST.name(), HttpMethod.PUT.name(),
                HttpMethod.DELETE.name()));
        api.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT,
                LAST_EVENT_ID));
        api.setExposedHeaders(List.of(HttpHeaders.LOCATION, HttpHeaders.RETRY_AFTER));
        api.setAllowCredentials(false);
        api.setMaxAge(properties.maxAge());
        source.registerCorsConfiguration(API_PATHS, api);
        return source;
    }
}
