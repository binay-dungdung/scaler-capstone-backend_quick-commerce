package com.binaydungdung.quickcommerce.search.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * index: enabled turns the Elasticsearch index on; while it is off, search uses the catalog's database search and
 * nothing is indexed. Searches read the alias {@code name}; the app writes the index {@code name-v<version>}, created
 * with shards and replicas (replicas must be below the number of Elasticsearch nodes for the index to be green).
 * Every checkInterval, an instance that has not found the index ready creates it if needed and, if the alias is not on
 * it yet, rebuilds it and moves the alias.
 * <p>
 * rebuild: reads batchSize products at a time. Only one instance rebuilds at a time, holding a lease for leaseFor that
 * it renews after every batch.
 * <p>
 * pauseAfterFailure: after the index fails a search, searches go to the database for this long before trying the
 * index again, so a down cluster does not slow every request by a timeout.
 */
@ConfigurationProperties("search")
public record SearchProperties(Index index, Rebuild rebuild, Duration pauseAfterFailure) {

    public SearchProperties {
        index = index == null ? new Index(null, null, null, null, null) : index;
        rebuild = rebuild == null ? new Rebuild(null, null) : rebuild;
        pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(10) : pauseAfterFailure;
        requirePositive(pauseAfterFailure, "pause-after-failure");
    }

    public record Index(Boolean enabled, String name, Integer shards, Integer replicas, Duration checkInterval) {

        public Index {
            enabled = enabled != null && enabled;
            name = name == null ? "products" : name;
            shards = shards == null ? 1 : shards;
            replicas = replicas == null ? 1 : replicas;
            checkInterval = checkInterval == null ? Duration.ofSeconds(30) : checkInterval;
            if (!name.matches("[a-z][a-z0-9_-]{0,100}")) {
                throw new IllegalArgumentException(
                        "search.index.name must be lower-case letters, digits, '-' or '_', starting with a letter");
            }
            if (shards < 1) {
                throw new IllegalArgumentException("search.index.shards must be at least 1");
            }
            if (replicas < 0) {
                throw new IllegalArgumentException("search.index.replicas must not be negative");
            }
            requirePositive(checkInterval, "index.check-interval");
        }
    }

    public record Rebuild(Integer batchSize, Duration leaseFor) {

        public Rebuild {
            batchSize = batchSize == null ? 500 : batchSize;
            leaseFor = leaseFor == null ? Duration.ofMinutes(2) : leaseFor;
            if (batchSize < 1 || batchSize > 5000) {
                throw new IllegalArgumentException("search.rebuild.batch-size must be between 1 and 5000");
            }
            requirePositive(leaseFor, "rebuild.lease-for");
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("search." + name + " must be positive");
        }
    }
}
