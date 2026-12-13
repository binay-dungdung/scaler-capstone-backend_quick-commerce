package com.binaydungdung.quickcommerce.search.testing;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One single-node Elasticsearch container for every test that needs one. It starts once per test run and
 * Testcontainers stops it when the JVM exits. Security is off and the heap is kept small, since it holds only test data.
 */
public final class TestElasticsearch {

    private static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("elasticsearch:8.18.8")
                    .asCompatibleSubstituteFor("docker.elastic.co/elasticsearch/elasticsearch"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m");

    static {
        ELASTICSEARCH.start();
    }

    private TestElasticsearch() {
    }

    /** The http://host:port address of the container. */
    public static String uri() {
        return "http://" + ELASTICSEARCH.getHttpHostAddress();
    }

    /** Points the app at the container and turns the index on, with no replicas, since there is one node. */
    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.elasticsearch.uris", TestElasticsearch::uri);
        registry.add("search.index.enabled", () -> "true");
        registry.add("search.index.replicas", () -> "0");
    }
}
