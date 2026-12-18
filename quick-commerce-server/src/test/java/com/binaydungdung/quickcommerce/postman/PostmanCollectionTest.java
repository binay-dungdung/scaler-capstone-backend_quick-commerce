package com.binaydungdung.quickcommerce.postman;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.server.PathContainer;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks postman/ against the running app's controllers, so a new or changed endpoint fails the build until the
 * collection has it: the Reference folder must call every endpoint, no request may call an endpoint that is not
 * there, every walkthrough request must check its answer, every variable the collection uses must be defined, and no
 * two items may share an id.
 */
class PostmanCollectionTest extends ServerTestBase {

    private static final Path POSTMAN = Path.of("..", "postman");
    private static final Path COLLECTION = POSTMAN.resolve("quick-commerce.postman_collection.json");
    private static final List<Path> ENVIRONMENTS = List.of(
            POSTMAN.resolve("environments/local.postman_environment.json"),
            POSTMAN.resolve("environments/proxy.postman_environment.json"));
    private static final Path RUN_SCRIPT = POSTMAN.resolve("run.sh");
    private static final String APP_HOST = "{{baseUrl}}";
    private static final String REFERENCE = "Reference";
    private static final String WALKTHROUGHS = "Walkthroughs";
    private static final String BY_HAND = "By hand";
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([^{}]+)}}");
    private static final Pattern RUN_SCRIPT_FOLDER = Pattern.compile("\"(\\d+\\. [^\"]+)\"");
    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode collection;
    private static List<PostmanRequest> requests;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @BeforeAll
    static void readCollection() throws IOException {
        collection = JSON.readTree(COLLECTION.toFile());
        requests = new ArrayList<>();
        collectRequests(collection.path("item"), "", requests);
    }

    @Test
    void referenceFolderWhenComparedWithControllersShouldCallEveryEndpoint() {
        List<PostmanRequest> reference = requests.stream()
                .filter(request -> request.folder().startsWith(REFERENCE) && request.callsApp())
                .toList();

        Set<String> missing = appEndpoints().stream()
                .filter(endpoint -> reference.stream().noneMatch(endpoint::isCalledBy))
                .map(Endpoint::toString)
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(missing).as("endpoints with no request in the Reference folder").isEmpty();
    }

    @Test
    void requestsWhenComparedWithControllersShouldOnlyCallEndpointsThatExist() {
        List<Endpoint> endpoints = appEndpoints();

        Set<String> unknown = requests.stream()
                .filter(PostmanRequest::callsApp)
                .filter(request -> endpoints.stream().noneMatch(endpoint -> endpoint.isCalledBy(request)))
                .map(PostmanRequest::toString)
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(requests).filteredOn(PostmanRequest::callsApp).hasSizeGreaterThan(100);
        assertThat(unknown).as("requests that call no endpoint of the app").isEmpty();
    }

    @Test
    void walkthroughRequestsShouldEachCheckTheAnswer() {
        Set<String> unchecked = requests.stream()
                .filter(request -> request.folder().startsWith(WALKTHROUGHS) && !request.checksAnswer())
                .map(PostmanRequest::toString)
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(unchecked).as("walkthrough requests without a pm.test").isEmpty();
    }

    @Test
    void environmentsShouldDefineEveryVariableTheCollectionUses() throws IOException {
        Set<String> collectionVariables = new TreeSet<>();
        collection.path("variable").forEach(variable -> collectionVariables.add(variable.path("key").asText()));
        Set<String> used = new TreeSet<>();
        Matcher matcher = VARIABLE.matcher(Files.readString(COLLECTION));
        while (matcher.find()) {
            if (!matcher.group(1).startsWith("$")) {
                used.add(matcher.group(1));
            }
        }

        for (Path environment : ENVIRONMENTS) {
            Set<String> defined = new TreeSet<>(collectionVariables);
            JSON.readTree(environment.toFile()).path("values")
                    .forEach(value -> defined.add(value.path("key").asText()));

            assertThat(used).as("variables used but not defined with %s", environment.getFileName())
                    .isSubsetOf(defined);
        }
    }

    @Test
    void runScriptShouldRunEveryWalkthroughExceptTheOnesByHand() throws IOException {
        Set<String> walkthroughs = new TreeSet<>();
        for (JsonNode folder : collection.path("item")) {
            if (folder.path("name").asText().equals(WALKTHROUGHS)) {
                folder.path("item").forEach(item -> walkthroughs.add(item.path("name").asText()));
            }
        }
        Set<String> run = new TreeSet<>();
        Matcher matcher = RUN_SCRIPT_FOLDER.matcher(Files.readString(RUN_SCRIPT));
        while (matcher.find()) {
            run.add(matcher.group(1));
        }

        assertThat(run).isEqualTo(walkthroughs.stream()
                .filter(name -> !name.contains(BY_HAND))
                .collect(Collectors.toCollection(TreeSet::new)));
    }

    @Test
    void itemsShouldEachHaveTheirOwnId() {
        List<String> ids = new ArrayList<>();
        collectIds(collection.path("item"), ids);

        assertThat(ids).as("item ids (Postman keeps items by id)")
                .hasSizeGreaterThan(100)
                .doesNotHaveDuplicates();
    }

    private List<Endpoint> appEndpoints() {
        List<Endpoint> endpoints = new ArrayList<>();
        handlerMapping.getHandlerMethods().forEach((info, handler) -> {
            if (handler.getBeanType().getPackageName().startsWith("com.binaydungdung.quickcommerce")) {
                endpoints.addAll(Endpoint.of(info));
            }
        });
        assertThat(endpoints).hasSizeGreaterThan(70);
        return endpoints;
    }

    private static void collectIds(JsonNode items, List<String> into) {
        for (JsonNode item : items) {
            into.add(item.path("id").asText());
            collectIds(item.path("item"), into);
        }
    }

    private static void collectRequests(JsonNode items, String folder, List<PostmanRequest> into) {
        for (JsonNode item : items) {
            String name = item.path("name").asText();
            if (item.has("item")) {
                collectRequests(item.path("item"), folder.isEmpty() ? name : folder + " / " + name, into);
            } else {
                into.add(PostmanRequest.of(folder, item));
            }
        }
    }

    private record Endpoint(String method, PathPattern pattern) {

        private static final PathPatternParser PARSER = new PathPatternParser();

        static List<Endpoint> of(RequestMappingInfo info) {
            List<Endpoint> endpoints = new ArrayList<>();
            for (var method : info.getMethodsCondition().getMethods()) {
                for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                    endpoints.add(new Endpoint(method.name(), PARSER.parse(pattern)));
                }
            }
            return endpoints;
        }

        boolean isCalledBy(PostmanRequest request) {
            return method.equals(request.method()) && pattern.matches(PathContainer.parsePath(request.path()));
        }

        @Override
        public String toString() {
            return method + " " + pattern.getPatternString();
        }
    }

    private record PostmanRequest(String folder, String name, String method, String host, String path,
                                  boolean checksAnswer) {

        /** Postman path variables (:orderId) and variables ({{orderId}}) become a sample value to match on. */
        static PostmanRequest of(String folder, JsonNode item) {
            JsonNode request = item.path("request");
            JsonNode url = request.path("url");
            StringBuilder path = new StringBuilder();
            for (JsonNode segment : url.path("path")) {
                String text = segment.asText();
                path.append('/').append(text.startsWith(":") || VARIABLE.matcher(text).find() ? "sample" : text);
            }
            boolean checksAnswer = false;
            for (JsonNode event : item.path("event")) {
                if (event.path("listen").asText().equals("test")) {
                    for (JsonNode line : event.path("script").path("exec")) {
                        checksAnswer |= line.asText().contains("pm.test(");
                    }
                }
            }
            return new PostmanRequest(folder, item.path("name").asText(), request.path("method").asText(),
                    url.path("host").path(0).asText(), path.toString(), checksAnswer);
        }

        boolean callsApp() {
            return APP_HOST.equals(host);
        }

        @Override
        public String toString() {
            return folder + " / " + name + " (" + method + " " + path + ")";
        }
    }
}
