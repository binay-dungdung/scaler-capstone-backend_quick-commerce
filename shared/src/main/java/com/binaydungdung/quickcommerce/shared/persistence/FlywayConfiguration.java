package com.binaydungdung.quickcommerce.shared.persistence;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;

/**
 * Migrates each feature's schema on its own. Every schema listed in spring.flyway.schemas gets its own Flyway run,
 * with its own history table inside that schema and its scripts from db/migration/&lt;schema&gt;, in the order listed.
 * One shared run would mix every feature's versions into one sequence, so two features could not both have a V1 and
 * each would have to know the others' numbers. Each run takes every other setting from spring.flyway, and Spring Boot
 * still runs this before Hibernate checks the tables. Identity's history stays where it was, in
 * identity.flyway_schema_history, so an existing database needs nothing done to it.
 *
 * <p>It lives in the shared module, not the server, so a module's tests can migrate more than one schema the same way.
 */
@org.springframework.context.annotation.Configuration
public class FlywayConfiguration {

    private static final Logger log = LoggerFactory.getLogger(FlywayConfiguration.class);

    @Bean
    FlywayMigrationStrategy migrateEachSchemaOnItsOwn() {
        return flyway -> {
            Configuration shared = flyway.getConfiguration();
            for (String schema : shared.getSchemas()) {
                log.info("Migrating schema {}", schema);
                Flyway.configure()
                        .configuration(shared)
                        .schemas(schema)
                        .defaultSchema(schema)
                        .locations("classpath:db/migration/" + schema)
                        .load()
                        .migrate();
            }
        };
    }
}