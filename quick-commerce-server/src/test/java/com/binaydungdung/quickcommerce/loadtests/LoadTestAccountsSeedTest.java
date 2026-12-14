package com.binaydungdung.quickcommerce.loadtests;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs load-tests/seed/accounts.sql with psql, as the load-test guide does, on a database migrated by the app's own
 * Flyway scripts, so a change to the identity tables that breaks the seed fails the build instead of the next load
 * test. Each test gets a new database.
 */
class LoadTestAccountsSeedTest {

    private static final Path SEED = Path.of("..", "load-tests", "seed", "accounts.sql");
    private static final String SEED_IN_CONTAINER = "/tmp/accounts.sql";
    private static final String DOMAIN = "@load-test.binaydungdung.example";
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(SEED), SEED_IN_CONTAINER);
    }

    private String database;
    private JdbcTemplate jdbc;

    @BeforeEach
    void createDatabase() {
        database = "seed_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(dataSource(POSTGRES.getDatabaseName())).execute("CREATE DATABASE " + database);
        DriverManagerDataSource dataSource = dataSource(database);
        for (String schema : flywaySchemas()) {
            Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .defaultSchema(schema)
                    .locations("classpath:db/migration/" + schema)
                    .load()
                    .migrate();
        }
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void dropDatabase() {
        new JdbcTemplate(dataSource(POSTGRES.getDatabaseName())).execute("DROP DATABASE " + database + " WITH (FORCE)");
    }

    @Test
    void seedWhenDatabaseIsNewShouldAddAccountsWithTheirRoles() throws Exception {
        ExecResult result = seed();

        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        assertThat(accountsByRole()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "PLATFORM_ADMIN", List.of("admin" + DOMAIN),
                "STORE_OPERATOR", List.of("operator-01" + DOMAIN, "operator-02" + DOMAIN),
                "RIDER", List.of("rider-0001" + DOMAIN, "rider-0002" + DOMAIN, "rider-0003" + DOMAIN),
                "CUSTOMER", List.of("customer-000001" + DOMAIN, "customer-000002" + DOMAIN, "customer-000003" + DOMAIN,
                        "customer-000004" + DOMAIN)));
        assertThat(jdbc.queryForList("SELECT DISTINCT status FROM identity.accounts", String.class))
                .containsExactly("ACTIVE");
    }

    @Test
    void seedWhenDoneShouldLetEveryAccountLogInWithTheLoadTestPasswordAtTheAppsStrength() throws Exception {
        seed();

        List<String> hashes = jdbc.queryForList("SELECT DISTINCT password_hash FROM identity.accounts", String.class);
        assertThat(hashes).hasSize(1);
        assertThat(new BCryptPasswordEncoder().matches("load-test-password", hashes.get(0))).isTrue();
        assertThat(hashes.get(0)).startsWith("$2a$" + appProperties().getProperty("identity.password.bcrypt-strength")
                + "$");
    }

    @Test
    void seedWhenRunAgainShouldAddNothingAndChangeNothing() throws Exception {
        seed();
        List<Map<String, Object>> before = jdbc.queryForList("SELECT id, email FROM identity.accounts ORDER BY email");

        ExecResult again = seed();

        assertThat(again.getExitCode()).as(again.getStderr()).isZero();
        assertThat(jdbc.queryForList("SELECT id, email FROM identity.accounts ORDER BY email")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity.account_roles", Integer.class)).isEqualTo(10);
    }

    @Test
    void seedWhenDatabaseHasARealAccountShouldRefuseAndAddNothing() throws Exception {
        jdbc.update("""
                INSERT INTO identity.accounts (id, email, password_hash, display_name, status, created_at)
                VALUES (gen_random_uuid(), 'binay@binaydungdung.example', 'not-a-real-hash', 'Binay', 'ACTIVE', now())""");

        ExecResult result = seed();

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr()).contains("accounts that are not load-test accounts");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity.accounts", Integer.class)).isEqualTo(1);
    }

    private ExecResult seed() throws Exception {
        return POSTGRES.execInContainer("psql", "-q", "-U", POSTGRES.getUsername(), "-d", database,
                "-v", "customers=4", "-v", "riders=3", "-v", "stores=2", "-f", SEED_IN_CONTAINER);
    }

    private Map<String, List<String>> accountsByRole() {
        return jdbc.queryForList("""
                        SELECT r.role, a.email FROM identity.account_roles r
                        JOIN identity.accounts a ON a.id = r.account_id ORDER BY a.email""")
                .stream()
                .collect(Collectors.groupingBy(row -> (String) row.get("role"),
                        Collectors.mapping(row -> (String) row.get("email"), Collectors.toList())));
    }

    /** The schemas in the order the app migrates them, from spring.flyway.schemas in application.yml. */
    private static List<String> flywaySchemas() {
        return List.of(appProperties().getProperty("spring.flyway.schemas").split(","));
    }

    private static Properties appProperties() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        return yaml.getObject();
    }

    private static DriverManagerDataSource dataSource(String name) {
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        return new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
