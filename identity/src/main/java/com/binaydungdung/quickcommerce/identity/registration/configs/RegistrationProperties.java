package com.binaydungdung.quickcommerce.identity.registration.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * linkUrl is the page of the web or mobile app that confirms the email. The emailed link is linkUrl with
 * "#token=..." added. A browser never sends the part after "#" to a server, so the token does not end up in access logs
 * or in the Referer header of anything the page loads. The page reads the token and sends it to the API itself.
 * A link works for linkValidFor. Every interval, the cleanup deletes pending registrations that expired longer than
 * keepFor ago, batchSize rows per transaction.
 */
@ConfigurationProperties("identity.registration")
public record RegistrationProperties(URI linkUrl, Duration linkValidFor, Cleanup cleanup) {

    public RegistrationProperties {
        linkUrl = linkUrl == null ? URI.create("http://localhost:3000/register/confirm") : linkUrl;
        linkValidFor = linkValidFor == null ? Duration.ofHours(24) : linkValidFor;
        cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
        if (!linkUrl.isAbsolute() || !("https".equals(linkUrl.getScheme()) || "http".equals(linkUrl.getScheme()))) {
            throw new IllegalArgumentException("identity.registration.link-url must be an absolute http or https URL");
        }
        if (linkUrl.getRawFragment() != null) {
            throw new IllegalArgumentException("identity.registration.link-url must not have a #fragment");
        }
        if (linkValidFor.toMinutes() < 1) {
            throw new IllegalArgumentException("identity.registration.link-valid-for must be at least 1 minute");
        }
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(7) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("identity.registration.cleanup.interval must be positive");
            }
            if (keepFor.isNegative()) {
                throw new IllegalArgumentException("identity.registration.cleanup.keep-for must not be negative");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("identity.registration.cleanup.batch-size must be at least 1");
            }
        }
    }
}