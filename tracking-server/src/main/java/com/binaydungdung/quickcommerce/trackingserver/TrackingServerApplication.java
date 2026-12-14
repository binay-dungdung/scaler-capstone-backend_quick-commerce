package com.binaydungdung.quickcommerce.trackingserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Live delivery tracking as a server of its own. It lives in its own package, not the root one, so Spring scans only
 * this server's configuration; {@link com.binaydungdung.quickcommerce.trackingserver.configs.TrackingServerConfiguration}
 * names every part of the other modules it runs.
 */
@SpringBootApplication
public class TrackingServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(TrackingServerApplication.class, args);
    }
}
