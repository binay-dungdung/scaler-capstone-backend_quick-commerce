package com.binaydungdung.quickcommerce.notification.email.migrations;

import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The outbox moved from the identity schema to the notification schema. A database from before the move must keep the
 * emails that were still waiting, so notification's V1 copies them. Each test gets a database of its own, because the
 * one the other tests share already has a migrated notification schema.
 */
class EmailOutboxMoveTest {

    private JdbcTemplate admin;
    private String name;
    private DataSource database;
    private JdbcTemplate jdbc;

    @BeforeEach
    void createEmptyDatabase() {
        admin = new JdbcTemplate(new DriverManagerDataSource(TestPostgres.jdbcUrl(), TestPostgres.username(),
                TestPostgres.password()));
        name = "outbox_move_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE DATABASE " + name);
        String url = TestPostgres.jdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        database = new DriverManagerDataSource(url, TestPostgres.username(), TestPostgres.password());
        jdbc = new JdbcTemplate(database);
    }

    @AfterEach
    void dropDatabase() {
        admin.execute("DROP DATABASE " + name + " WITH (FORCE)");
    }

    @Test
    void migrateWhenIdentityOutboxExistsShouldCopyWaitingAndGivenUpEmails() {
        jdbc.execute("CREATE SCHEMA identity");
        jdbc.execute("""
                CREATE TABLE identity.email_outbox (
                    id UUID PRIMARY KEY, recipient VARCHAR(254) NOT NULL, subject VARCHAR(200) NOT NULL, body TEXT,
                    created_at TIMESTAMPTZ NOT NULL, next_attempt_at TIMESTAMPTZ NOT NULL,
                    attempts INTEGER NOT NULL DEFAULT 0, last_error VARCHAR(500), failed_at TIMESTAMPTZ)""");
        UUID waiting = UUID.randomUUID();
        UUID givenUp = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO identity.email_outbox (id, recipient, subject, body, created_at, next_attempt_at, attempts)
                VALUES (?, 'binay@example.com', 'Confirm your email', 'Open the link', '2026-12-12T10:00:00Z',
                        '2026-12-12T10:00:30Z', 1)""", waiting);
        jdbc.update("""
                INSERT INTO identity.email_outbox (id, recipient, subject, body, created_at, next_attempt_at, attempts,
                                                   last_error, failed_at)
                VALUES (?, 'binay@example.com', 'Reset your password', NULL, '2026-12-12T09:00:00Z',
                        '2026-12-12T09:00:00Z', 8, '550 mailbox unavailable', '2026-12-12T09:30:00Z')""", givenUp);

        migrateNotificationSchema();

        Map<String, Object> copied = jdbc.queryForMap("SELECT * FROM notification.email_outbox WHERE id = ?", waiting);
        assertThat(copied).containsEntry("recipient", "binay@example.com")
                .containsEntry("subject", "Confirm your email")
                .containsEntry("body", "Open the link")
                .containsEntry("attempts", 1);
        assertThat(jdbc.queryForObject("SELECT last_error FROM notification.email_outbox WHERE id = ?", String.class,
                givenUp)).isEqualTo("550 mailbox unavailable");
    }

    @Test
    void migrateWhenDatabaseIsNewShouldCreateEmptyOutbox() {
        migrateNotificationSchema();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.email_outbox", Long.class)).isZero();
    }

    private void migrateNotificationSchema() {
        Flyway.configure()
                .dataSource(database)
                .schemas("notification")
                .defaultSchema("notification")
                .locations("classpath:db/migration/notification")
                .load()
                .migrate();
    }
}
