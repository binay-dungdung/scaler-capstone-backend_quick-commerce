package com.binaydungdung.quickcommerce.searchserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Product search as a server of its own. It lives in its own package, not the root one, so Spring scans only this
 * server's configuration; {@link com.binaydungdung.quickcommerce.searchserver.configs.SearchServerConfiguration}
 * names every part of the other modules it runs.
 */
@SpringBootApplication
public class SearchServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(SearchServerApplication.class, args);
    }
}
