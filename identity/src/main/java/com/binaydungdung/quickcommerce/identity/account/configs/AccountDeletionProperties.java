package com.binaydungdung.quickcommerce.identity.account.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * loginWithin: deleting your own account needs the session it is done from to have started at most this long ago,
 * by logging in with a password or a code. Between 1 minute and 1 hour.
 */
@ConfigurationProperties("identity.account-deletion")
public record AccountDeletionProperties(Duration loginWithin) {

    public AccountDeletionProperties {
        loginWithin = loginWithin == null ? Duration.ofMinutes(10) : loginWithin;
        if (loginWithin.compareTo(Duration.ofMinutes(1)) < 0 || loginWithin.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("identity.account-deletion.login-within must be between 1 minute and "
                    + "1 hour");
        }
    }
}
