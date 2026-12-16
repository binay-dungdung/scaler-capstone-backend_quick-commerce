package com.binaydungdung.quickcommerce.deploy;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the production setup in deploy/ against the code and the local setup, so a new setting, secret or route
 * fails the build instead of the next deploy: deploy/compose.yaml must run every server from its pushed image with
 * only settings it reads and every one it needs, pass secrets as files only, publish nothing but Caddy's web ports
 * and cap every log; Caddy must split the paths between the servers exactly as nginx does locally; the scripts and
 * examples must know every secret and required setting; and CI must run the production test in both layouts.
 */
class DeploySetupTest {

    private static final Path ROOT = Path.of("..");
    private static final Path DEPLOY = ROOT.resolve("deploy");
    private static final Path COMPOSE = DEPLOY.resolve("compose.yaml");
    private static final Path WORKFLOW = ROOT.resolve(".github/workflows/ci.yml");
    private static final Pattern MODULE = Pattern.compile("<module>([^<]+)</module>");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)(:[^}]*)?}");
    private static final Pattern REQUIRED = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*):\\?");
    private static final Pattern SETTING_LINE = Pattern.compile("(?m)^#?\\s*([A-Z][A-Z0-9_]*)=");
    private static final Pattern MAX_CONNECTIONS = Pattern.compile("max_connections=(\\d+)");
    private static final Pattern NGINX_LOCATION =
            Pattern.compile("location\\s+(=|\\^~|~)?\\s*(\\S+)\\s*\\{\\s*proxy_pass\\s+http://(\\w+);");
    private static final Pattern CADDY_PATHS = Pattern.compile("@\\w+\\s+(path|path_regexp)\\s+([^\\n]+)\\n"
            + "handle @\\w+\\s*\\{\\s*import upstream (\\S+) \\d+");
    private static final Set<String> ONE_OFF_SERVICES = Set.of("kafka-data-owner");

    private static String composeText;
    private static Map<String, Object> compose;
    private static List<String> servers;

    @BeforeAll
    static void readFiles() throws IOException {
        composeText = Files.readString(COMPOSE);
        compose = new Yaml().load(composeText);
        servers = bootableModules();
    }

    @Test
    void deployComposeWhenComparedWithBootableModulesShouldRunEveryServerFromItsPushedImage() {
        assertThat(servers).containsExactlyInAnyOrder("quick-commerce-server", "search-server", "tracking-server");

        for (String server : servers) {
            Map<String, Object> service = service(server);
            assertThat(String.valueOf(service.get("image"))).as(server + " image")
                    .matches("\\$\\{IMAGE_REGISTRY:-ghcr\\.io/binay-dungdung}/" + server + ":\\$\\{IMAGE_TAG:\\?.*}");
            assertThat(service).as(server + " is pulled, never built on the server").doesNotContainKey("build");
            assertThat(service).as(server + " leaves room for a second container during a deploy")
                    .doesNotContainKeys("ports", "container_name");
        }
    }

    @Test
    void deployEnvironmentWhenComparedWithApplicationYmlShouldOnlySetVariablesTheServerReads() throws IOException {
        for (String server : servers) {
            Set<String> reads = placeholders(server).keySet();

            Set<String> unknown = environment(server).keySet().stream()
                    .filter(name -> !reads.contains(name))
                    .collect(Collectors.toCollection(TreeSet::new));

            assertThat(unknown).as(server + " variables its application.yml never reads").isEmpty();
        }
    }

    @Test
    void deployComposeWhenComparedWithApplicationYmlShouldSetEveryVariableWithoutDefault() throws IOException {
        for (String server : servers) {
            Set<String> given = new TreeSet<>(environment(server).keySet());
            given.addAll(secretTargets(server));

            Set<String> missing = placeholders(server).entrySet().stream()
                    .filter(placeholder -> !placeholder.getValue())
                    .map(Map.Entry::getKey)
                    .filter(name -> !given.contains(name))
                    .collect(Collectors.toCollection(TreeSet::new));

            assertThat(missing).as(server + " variables with no default").isEmpty();
        }
    }

    @Test
    void deploySecretsWhenComparedWithApplicationYmlShouldBeFilesTheServerReadsAndNeverVariables() throws IOException {
        for (String server : servers) {
            Set<String> reads = placeholders(server).keySet();
            Set<String> secrets = secretTargets(server);

            assertThat(secrets).as(server + " secrets").isNotEmpty().allMatch(reads::contains);
            assertThat(environment(server).keySet()).as(server + " environment").doesNotContainAnyElementsOf(secrets);
        }
        // Blank by default in application.yml, but needed in production: the server refuses to start without the
        // first four, and Redis and Elasticsearch need passwords here
        assertThat(secretTargets("quick-commerce-server")).contains("DB_PASSWORD", "IDENTITY_JWT_PRIVATE_KEY",
                "IDENTITY_OTP_SECRET", "PAYMENT_WEBHOOK_SECRET", "REDIS_PASSWORD", "ELASTICSEARCH_PASSWORD");
        assertThat(environment("postgres")).doesNotContainKey("POSTGRES_PASSWORD")
                .containsEntry("POSTGRES_PASSWORD_FILE", "/run/secrets/POSTGRES_PASSWORD");
    }

    @Test
    void createSecretsScriptWhenComparedWithDeployComposeShouldWriteEveryFile() throws IOException {
        String script = Files.readString(DEPLOY.resolve("scripts/create-secrets.sh"));

        for (Object secret : map(compose.get("secrets")).values()) {
            String file = String.valueOf(map(secret).get("file"));
            assertThat(file).startsWith("${SECRETS_DIR:-/etc/quick-commerce/secrets}/");
            String name = file.substring(file.lastIndexOf('/') + 1);
            assertThat(script).as("deploy/scripts/create-secrets.sh writes " + name).contains("create " + name + " ");
        }
    }

    @Test
    void deployComposeWhenReadShouldPublishOnlyCaddysWebPorts() {
        Map<String, Object> services = map(compose.get("services"));

        Set<String> publishing = services.entrySet().stream()
                .filter(service -> map(service.getValue()).containsKey("ports"))
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(publishing).containsExactly("caddy");
        assertThat(list(service("caddy").get("ports"))).map(String::valueOf)
                .containsExactlyInAnyOrder("80:80", "443:443", "443:443/udp");
    }

    @Test
    void deployComposeWhenReadShouldRestartEveryLongRunningServiceAndCapItsLog() {
        Map<String, Object> services = map(compose.get("services"));

        for (Map.Entry<String, Object> entry : services.entrySet()) {
            if (ONE_OFF_SERVICES.contains(entry.getKey())) {
                continue;
            }
            Map<String, Object> service = map(entry.getValue());
            assertThat(service.get("restart")).as(entry.getKey() + " restart").isEqualTo("unless-stopped");
            Map<String, Object> logging = map(service.get("logging"));
            assertThat(logging).as(entry.getKey() + " logging").isNotNull().containsEntry("driver", "local");
            assertThat(map(logging.get("options"))).containsKeys("max-size", "max-file");
        }
    }

    @Test
    void caddySplitRoutesWhenComparedWithNginxSplitConfShouldSendTheSamePathsToEachServer() throws IOException {
        Map<String, Set<String>> nginx = new TreeMap<>();
        Matcher locations = NGINX_LOCATION.matcher(Files.readString(ROOT.resolve("proxy/split.conf")));
        while (locations.find()) {
            String server = locations.group(3).replace('_', '-');
            if (!"/".equals(locations.group(2))) {
                nginx.computeIfAbsent(server, key -> new TreeSet<>()).add(route(locations.group(1), locations.group(2)));
            }
        }

        Map<String, Set<String>> caddy = new TreeMap<>();
        Matcher matchers = CADDY_PATHS.matcher(Files.readString(DEPLOY.resolve("caddy/routes/split.caddy")));
        while (matchers.find()) {
            for (String path : matchers.group(2).trim().split("\\s+")) {
                String route = "path_regexp".equals(matchers.group(1)) ? "regex " + path
                        : path.endsWith("*") ? "prefix " + path.substring(0, path.length() - 1) : "exact " + path;
                caddy.computeIfAbsent(matchers.group(3), key -> new TreeSet<>()).add(route);
            }
        }

        assertThat(nginx).containsOnlyKeys("search-server", "tracking-server");
        // nginx lists the two order paths as two regexes; Caddy as one with an alternation
        Set<String> nginxTracking = nginx.get("tracking-server");
        assertThat(nginxTracking).contains("regex ^/api/v1/orders/[^/]+/delivery$",
                "regex ^/api/v1/orders/[^/]+/updates$");
        nginxTracking.remove("regex ^/api/v1/orders/[^/]+/delivery$");
        nginxTracking.remove("regex ^/api/v1/orders/[^/]+/updates$");
        nginxTracking.add("regex ^/api/v1/orders/[^/]+/(delivery|updates)$");
        assertThat(caddy).isEqualTo(nginx);
        assertThat(Files.readString(DEPLOY.resolve("caddy/routes/split.caddy")))
                .contains("handle {\n\timport upstream quick-commerce-server 8080\n}");
    }

    @Test
    void caddyfileWhenReadShouldServeEachDomainAndImportTheLayoutsRoutes() throws IOException {
        String caddyfile = Files.readString(DEPLOY.resolve("caddy/Caddyfile"));

        assertThat(caddyfile).contains("{$API_DOMAIN} {", "{$GRAFANA_DOMAIN} {",
                "import routes/{$PROXY_LAYOUT}.caddy", "dynamic a {args[0]} {args[1]}");
        assertThat(DEPLOY.resolve("caddy/routes/one-app.caddy")).content()
                .contains("import upstream quick-commerce-server 8080");
        assertThat(map(service("caddy").get("environment")))
                .containsKeys("API_DOMAIN", "GRAFANA_DOMAIN", "PROXY_LAYOUT", "ACME_EMAIL");
    }

    @Test
    void restoreDrillWhenComparedWithDeployComposeShouldKeepTheSettingsRecoveryChecks() throws IOException {
        Matcher live = MAX_CONNECTIONS.matcher(String.join(" ", list(service("postgres").get("command")).stream()
                .map(String::valueOf).toList()));
        Matcher drill = MAX_CONNECTIONS.matcher(Files.readString(DEPLOY.resolve("scripts/restore-drill.sh")));

        assertThat(live.find()).as("compose.yaml sets max_connections").isTrue();
        assertThat(drill.find()).as("restore-drill.sh sets max_connections").isTrue();
        assertThat(drill.group(1)).as("a recovering server needs at least the primary's max_connections")
                .isEqualTo(live.group(1));
        assertThat(Files.readString(DEPLOY.resolve("scripts/restore-drill.sh"))).contains("archive_mode=off");
    }

    @Test
    void envExamplesWhenComparedWithDeployComposeShouldNameEveryRequiredSetting() throws IOException {
        Set<String> required = REQUIRED.matcher(composeText).results()
                .map(result -> result.group(1))
                .collect(Collectors.toCollection(TreeSet::new));

        for (Path example : List.of(DEPLOY.resolve("env.example"), DEPLOY.resolve("test/test.env"))) {
            Set<String> named = SETTING_LINE.matcher(Files.readString(example)).results()
                    .map(result -> result.group(1))
                    .collect(Collectors.toSet());
            assertThat(named).as(example + " names every ${NAME:?} of deploy/compose.yaml").containsAll(required);
        }
    }

    @Test
    void workflowWhenReadShouldTestTheProductionSetupInBothLayoutsAndPushThePostgresImage() throws IOException {
        Map<String, Object> jobs = map(new Yaml().<Map<String, Object>>load(Files.readString(WORKFLOW)).get("jobs"));

        Map<String, Object> deployTest = map(jobs.get("deploy-test"));
        assertThat(deployTest).as("deploy-test job").isNotNull();
        assertThat(list(map(map(deployTest.get("strategy")).get("matrix")).get("layout")))
                .containsExactly("one-app", "split");
        assertThat(list(deployTest.get("steps")).stream().map(step -> String.valueOf(map(step).get("run"))))
                .anyMatch(run -> run.contains("deploy/test/run.sh"));
        assertThat(list(map(jobs.get("images")).get("needs"))).contains("deploy-test");

        Map<String, Object> image = list(map(jobs.get("postgres-image")).get("steps")).stream()
                .map(DeploySetupTest::map)
                .filter(step -> String.valueOf(step.get("uses")).startsWith("docker/build-push-action@"))
                .map(step -> map(step.get("with")))
                .findFirst()
                .orElseThrow();
        assertThat(image).containsEntry("context", "deploy/postgres");
        assertThat(String.valueOf(service("postgres").get("image"))).contains("/quick-commerce-postgres:");
    }

    private static String route(String modifier, String path) {
        if ("=".equals(modifier)) {
            return "exact " + path;
        }
        if ("^~".equals(modifier)) {
            return "prefix " + path;
        }
        return "regex " + path;
    }

    private static List<String> bootableModules() throws IOException {
        Matcher modules = MODULE.matcher(Files.readString(ROOT.resolve("pom.xml")));
        return modules.results()
                .map(result -> result.group(1))
                .filter(module -> {
                    try {
                        return Files.readString(ROOT.resolve(module).resolve("pom.xml"))
                                .contains("<artifactId>spring-boot-maven-plugin</artifactId>");
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                })
                .toList();
    }

    /** Variable names in the module's application.yml, each with whether it has a default. */
    private static Map<String, Boolean> placeholders(String module) throws IOException {
        String yml = Files.readString(ROOT.resolve(module).resolve("src/main/resources/application.yml"));
        return PLACEHOLDER.matcher(yml).results()
                .collect(Collectors.toMap(result -> result.group(1), result -> result.group(2) != null,
                        (first, second) -> first && second));
    }

    private static Map<String, Object> environment(String serviceName) {
        Object environment = service(serviceName).get("environment");
        return environment == null ? Map.of() : map(environment);
    }

    private static Set<String> secretTargets(String serviceName) {
        return list(service(serviceName).get("secrets")).stream()
                .map(secret -> secret instanceof Map<?, ?> withTarget ? String.valueOf(withTarget.get("target"))
                        : String.valueOf(secret))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Map<String, Object> service(String name) {
        Map<String, Object> service = map(map(compose.get("services")).get(name));
        assertThat(service).as("deploy/compose.yaml service " + name).isNotNull();
        return service;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value) {
        return value == null ? List.of() : (List<Object>) value;
    }
}
