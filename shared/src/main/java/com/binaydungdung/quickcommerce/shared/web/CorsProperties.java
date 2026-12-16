package com.binaydungdung.quickcommerce.shared.web;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.List;

/**
 * Which web apps, on other origins than the API, may call it from a browser.
 *
 * <ul>
 *   <li>allowedOrigins: exact origins, such as https://track.binaydungdung.example: a scheme, a host and a port when
 *       it is not the usual one, and nothing else. Empty, the default, lets no other origin in. A wildcard is
 *       refused, so a new site never gets in without being named.</li>
 *   <li>maxAge: how long a browser may keep a preflight answer before it asks again.</li>
 * </ul>
 */
@ConfigurationProperties("cors")
public record CorsProperties(List<String> allowedOrigins, Duration maxAge) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        maxAge = maxAge == null ? Duration.ofHours(1) : maxAge;
        allowedOrigins.forEach(CorsProperties::checkOrigin);
        if (maxAge.isNegative() || maxAge.compareTo(Duration.ofHours(2)) > 0) {
            throw new IllegalArgumentException("cors.max-age must be between 0 and 2 hours, the most browsers keep");
        }
    }

    private static void checkOrigin(String origin) {
        URI uri;
        try {
            uri = new URI(origin);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("cors.allowed-origins has an origin that is not a URL: " + origin, e);
        }
        boolean web = "https".equals(uri.getScheme()) || "http".equals(uri.getScheme());
        boolean originOnly = uri.getRawPath() != null && uri.getRawPath().isEmpty() && uri.getRawQuery() == null
                && uri.getRawFragment() == null && uri.getRawUserInfo() == null;
        if (!web || uri.getHost() == null || uri.getHost().contains("*") || !originOnly) {
            throw new IllegalArgumentException("cors.allowed-origins takes exact origins like "
                    + "https://track.binaydungdung.example, with no path, wildcard or trailing slash: " + origin);
        }
    }
}
