package com.binaydungdung.quickcommerce.docker;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the Docker and CI files against the code, so a new server, a renamed setting or a new required secret fails
 * the build instead of the next container start: compose.yaml must run every bootable module with only settings that
 * module reads, give it every setting that has no default, pass secrets as files only, and the CI workflow must build
 * an image of every server with actions pinned to a commit. The live delivery demo, from its own repo's image, must
 * call the API where nginx publishes it, from an origin the servers allow, and only when asked for.
 */
class DockerSetupTest {

    private static final Path ROOT = Path.of("..");
    private static final Path COMPOSE = ROOT.resolve("compose.yaml");
    private static final Path DOCKER_IGNORE = ROOT.resolve(".dockerignore");
    private static final Path CREATE_SECRETS = ROOT.resolve("docker/create-secrets.sh");
    private static final Path WORKFLOW = ROOT.resolve(".github/workflows/ci.yml");
    private static final String DEMO_DEV_ORIGIN = "http://localhost:5173";
    private static final Pattern PUBLISHED_PORT = Pattern.compile("127\\.0\\.0\\.1:(\\d+):(\\d+)");
    private static final Pattern DEFAULT_VALUE = Pattern.compile("\\$\\{[A-Z_]+:-([^}]*)}");
    private static final Pattern MODULE = Pattern.compile("<module>([^<]+)</module>");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)(:[^}]*)?}");
    private static final Pattern USES = Pattern.compile("uses:\\s*(\\S+)");
    private static final Pattern PINNED = Pattern.compile("[^@]+@[0-9a-f]{40}");

    private static Map<String, Object> compose;
    private static List<String> servers;

    @BeforeAll
    static void readFiles() throws IOException {
        compose = new Yaml().load(Files.readString(COMPOSE));
        servers = bootableModules();
    }

    @Test
    void bootableModulesWhenReadFromPomShouldBeTheThreeServers() {
        assertThat(servers).containsExactlyInAnyOrder("quick-commerce-server", "search-server", "tracking-server");
    }

    @Test
    void composeFileWhenComparedWithBootableModulesShouldBuildEveryServerFromItsOwnJar() throws IOException {
        String dockerIgnore = Files.readString(DOCKER_IGNORE);

        for (String server : servers) {
            Map<String, Object> service = service(server);
            Map<String, Object> build = map(service.get("build"));
            assertThat(map(build.get("args"))).as(server + " build args").containsEntry("SERVER", server);
            assertThat(dockerIgnore).as(".dockerignore lets the jar in")
                    .contains("!" + server + "/target/" + server + ".jar");
        }
    }

    @Test
    void composeEnvironmentWhenComparedWithApplicationYmlShouldOnlySetVariablesTheServerReads() throws IOException {
        for (String server : servers) {
            Set<String> reads = placeholders(server).keySet();

            Set<String> unknown = environment(server).keySet().stream()
                    .filter(name -> !reads.contains(name))
                    .collect(Collectors.toCollection(TreeSet::new));

            assertThat(unknown).as(server + " variables its application.yml never reads").isEmpty();
        }
    }

    @Test
    void composeFileWhenComparedWithApplicationYmlShouldSetEveryVariableWithoutDefault() throws IOException {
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
    void composeSecretsWhenComparedWithApplicationYmlShouldNameVariablesTheServerReads() throws IOException {
        for (String server : servers) {
            Set<String> reads = placeholders(server).keySet();

            assertThat(secretTargets(server)).as(server + " secrets").isNotEmpty().allMatch(reads::contains);
        }
        // Defaults to blank in application.yml, but the main server refuses to start without them
        assertThat(secretTargets("quick-commerce-server")).containsExactlyInAnyOrder(
                "DB_PASSWORD", "IDENTITY_JWT_PRIVATE_KEY", "IDENTITY_OTP_SECRET", "PAYMENT_WEBHOOK_SECRET");
    }

    @Test
    void composeEnvironmentWhenSecretsAreFilesShouldNeverRepeatThemAsVariables() {
        for (String server : servers) {
            Set<String> secrets = secretTargets(server);

            assertThat(environment(server).keySet()).as(server + " environment").doesNotContainAnyElementsOf(secrets);
        }
        assertThat(environment("postgres")).doesNotContainKey("POSTGRES_PASSWORD")
                .containsEntry("POSTGRES_PASSWORD_FILE", "/run/secrets/db-password");
    }

    @Test
    void createSecretsScriptWhenComparedWithComposeShouldWriteEveryFile() throws IOException {
        String script = Files.readString(CREATE_SECRETS);

        for (Object secret : map(compose.get("secrets")).values()) {
            String file = String.valueOf(map(secret).get("file"));
            String name = file.substring(file.lastIndexOf('/') + 1);
            assertThat(script).as("docker/create-secrets.sh writes " + name).contains("create " + name + " ");
        }
    }

    @Test
    void workflowWhenReadShouldTestOnceAndBuildAnImageOfEveryServer() throws IOException {
        String workflow = Files.readString(WORKFLOW);
        Map<String, Object> jobs = map(new Yaml().<Map<String, Object>>load(workflow).get("jobs"));

        assertThat(workflow).contains("run: mvn -B -ntp clean verify");
        Map<String, Object> matrix = map(map(map(jobs.get("images")).get("strategy")).get("matrix"));
        List<String> imageServers = list(matrix.get("include")).stream()
                .map(entry -> String.valueOf(map(entry).get("server")))
                .toList();
        assertThat(imageServers).containsExactlyInAnyOrderElementsOf(servers);
        Map<String, Object> layouts = map(map(map(jobs.get("system-test")).get("strategy")).get("matrix"));
        assertThat(list(layouts.get("layout"))).containsExactly("one-app", "split");
    }

    @Test
    void workflowWhenReadShouldPinEveryActionToACommit() throws IOException {
        Matcher uses = USES.matcher(Files.readString(WORKFLOW));
        List<String> actions = uses.results().map(result -> result.group(1)).toList();

        assertThat(actions).isNotEmpty().allMatch(action -> PINNED.matcher(action).matches());
    }

    @Test
    void liveDeliveryDemoWhenComparedWithComposeShouldCallTheProxyFromAnAllowedOrigin() {
        String proxyPort = publishedPort("proxy");
        String demoOrigin = "http://localhost:" + publishedPort("live-delivery-demo");

        for (String server : servers) {
            Matcher allowed = DEFAULT_VALUE.matcher(String.valueOf(environment(server).get("CORS_ALLOWED_ORIGINS")));
            assertThat(allowed.matches()).as(server + " CORS_ALLOWED_ORIGINS has a default").isTrue();
            assertThat(List.of(allowed.group(1).split(","))).as(server + " allowed origins")
                    .contains(demoOrigin, DEMO_DEV_ORIGIN);
        }
        assertThat(environment("live-delivery-demo")).containsEntry("API_BASE_URL", "http://localhost:" + proxyPort);
        assertThat(list(service("live-delivery-demo").get("profiles"))).containsExactly("demo");
        assertThat(service("live-delivery-demo")).doesNotContainKey("build");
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

    /** The host port of the service's one port published on 127.0.0.1. */
    private static String publishedPort(String serviceName) {
        List<Object> ports = list(service(serviceName).get("ports"));
        assertThat(ports).as(serviceName + " ports").hasSize(1);
        Matcher port = PUBLISHED_PORT.matcher(String.valueOf(ports.get(0)));
        assertThat(port.matches()).as(serviceName + " publishes on 127.0.0.1 only").isTrue();
        return port.group(1);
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
        assertThat(service).as("compose.yaml service " + name).isNotNull();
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
