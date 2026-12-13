package com.binaydungdung.quickcommerce.identity.passwordreset.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * linkUrl is the page of the web or mobile app where a new password is typed. The emailed link is linkUrl with
 * "#token=..." added, so, as with the registration link, the token never reaches a server's access log. A link works
 * for linkValidFor, which is kept short because the link can take over the account. Every interval, the cleanup deletes
 * resets that expired longer than keepFor ago, batchSize rows per transaction.
 */
@ConfigurationProperties("identity.password-reset")
public record PasswordResetProperties(URI linkUrl, Duration linkValidFor, Cleanup cleanup) {

    public PasswordResetProperties {
        linkUrl = linkUrl == null ? URI.create("http://localhost:3000/password-reset") : linkUrl;
        linkValidFor = linkValidFor == null ? Duration.ofMinutes(30) : linkValidFor;
        cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
        if (!linkUrl.isAbsolute() || !("https".equals(linkUrl.getScheme()) || "http".equals(linkUrl.getScheme()))) {
            throw new IllegalArgumentException("identity.password-reset.link-url must be an absolute http or https URL");
        }
        if (linkUrl.getRawFragment() != null) {
            throw new IllegalArgumentException("identity.password-reset.link-url must not have a #fragment");
        }
        if (linkValidFor.toMinutes() < 1) {
            throw new IllegalArgumentException("identity.password-reset.link-valid-for must be at least 1 minute");
        }
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(7) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("identity.password-reset.cleanup.interval must be positive");
            }
            if (keepFor.isNegative()) {
                throw new IllegalArgumentException("identity.password-reset.cleanup.keep-for must not be negative");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("identity.password-reset.cleanup.batch-size must be at least 1");
            }
        }
    }
}