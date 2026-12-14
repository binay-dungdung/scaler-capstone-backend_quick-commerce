package com.binaydungdung.quickcommerce.searchserver;

import com.binaydungdung.quickcommerce.catalog.api.AddCategoryCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddProductCommand;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.CategoryDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.controllers.CatalogController;
import com.binaydungdung.quickcommerce.identity.testing.TestAccessTokens;
import com.binaydungdung.quickcommerce.identity.token.services.JwtSigningKeys;
import com.binaydungdung.quickcommerce.inventory.services.ReservationExpiry;
import com.binaydungdung.quickcommerce.messaging.api.DirectEventPublisher;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.messaging.testing.TestKafka;
import com.binaydungdung.quickcommerce.search.controllers.ProductSearchController;
import com.binaydungdung.quickcommerce.search.events.SearchIndexConsumer;
import com.binaydungdung.quickcommerce.search.testing.TestElasticsearch;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.persistence.FlywayConfiguration;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The search server on its own, with a real database, Redis, Kafka and Elasticsearch. The database is migrated here
 * as the main server would migrate it, since the search server never migrates. Access tokens come from {@link
 * TestAccessTokens}, which stands in for the identity server. Product events are sent to Kafka by the test, because
 * the outbox relay runs only on the main server.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "management.server.port=",
        "spring.flyway.enabled=true",
        "search.index.check-interval=PT1S",
        "messaging.retry.attempts=2",
        "messaging.retry.first-delay=PT0.2S",
        "messaging.retry.max-delay=PT1S"
})
@Import(FlywayConfiguration.class)
class SearchServerApplicationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private CatalogService catalog;
    @Autowired
    private DirectEventPublisher directEvents;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "messaging", "notification", "identity", "storenetwork", "catalog",
                "inventory");
        TestRedis.register(registry);
        TestKafka.register(registry);
        TestElasticsearch.register(registry);
        TestAccessTokens.register(registry);
    }

    @Test
    void contextShouldRunSearchButNotTheRestOfTheApp() {
        assertThat(context.getBeansOfType(ProductSearchController.class)).hasSize(1);
        assertThat(context.getBeansOfType(SearchIndexConsumer.class)).hasSize(1);
        assertThat(context.getBeansOfType(CatalogController.class)).isEmpty();
        assertThat(context.getBeansOfType(OutboxRelay.class)).isEmpty();
        assertThat(context.getBeansOfType(ReservationExpiry.class)).isEmpty();
        assertThat(context.getBeansOfType(JwtSigningKeys.class)).isEmpty();
    }

    @Test
    void searchWhenProductEventArrivesShouldFindProduct() throws Exception {
        String word = uniqueWord();
        UUID productId = UUID.randomUUID();
        Instant now = Instant.now();

        assertThat(directEvents.publish(new ProductChanged(UUID.randomUUID(), now, UUID.randomUUID(),
                Optional.empty(), productId, 1, "Toned Milk " + word, "Amul", null, "500 ml", UUID.randomUUID(),
                "Milk", null, null, new BigDecimal("30.00"), new BigDecimal("28.00"), "INR", 5, true, now)))
                .isTrue();

        eventually(() -> mockMvc.perform(get(ProductSearchController.SEARCH_PATH).param("q", "milk " + word))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(1))
                .andExpect(jsonPath("$.products[0].id").value(productId.toString())));
    }

    @Test
    void rebuildShouldReadProductsFromDatabase() throws Exception {
        String word = uniqueWord();
        ProductDetails ghee = addProduct("Cow Ghee " + word);

        mockMvc.perform(post("/api/v1/admin/search/index/rebuild").with(caller("PLATFORM_ADMIN")))
                .andExpect(status().isAccepted());

        eventually(() -> mockMvc.perform(get(ProductSearchController.SEARCH_PATH).param("q", "ghee " + word))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(1))
                .andExpect(jsonPath("$.products[0].id").value(ghee.id().value().toString())));
    }

    @Test
    void searchIndexStatusShouldBeForPlatformAdminsOnly() throws Exception {
        mockMvc.perform(get("/api/v1/admin/search/index"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/search/index").with(caller("CATALOG_ADMIN")))
                .andExpect(status().isForbidden());
        eventually(() -> mockMvc.perform(get("/api/v1/admin/search/index").with(caller("PLATFORM_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(jsonPath("$.alias").value("products")));
    }

    @Test
    void requestWhenSessionHasEndedShouldReturn401() throws Exception {
        UUID sessionId = TestAccessTokens.activeSession(redis);
        String token = TestAccessTokens.token(UUID.randomUUID(), sessionId, "PLATFORM_ADMIN");
        TestAccessTokens.endSession(redis, sessionId);

        mockMvc.perform(get("/api/v1/admin/search/index").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requestWhenSessionIsNotInCacheShouldAskSessionsTable() throws Exception {
        String token = TestAccessTokens.token(UUID.randomUUID(), UUID.randomUUID(), "PLATFORM_ADMIN");

        mockMvc.perform(get("/api/v1/admin/search/index").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requestWhenPathBelongsToAnotherServerShouldBeRefused() throws Exception {
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/categories").with(caller("CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/dead-letters").with(caller("PLATFORM_ADMIN")))
                .andExpect(status().isForbidden());
    }

    private RequestPostProcessor caller(String role) {
        String token = TestAccessTokens.token(UUID.randomUUID(), TestAccessTokens.activeSession(redis), role);
        return request -> {
            request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            return request;
        };
    }

    private ProductDetails addProduct(String name) {
        CategoryDetails category = success(catalog.addCategory(new AddCategoryCommand("Ghee " + uniqueWord(), null)));
        return success(catalog.addProduct(new AddProductCommand(name, "Amul", null, "500 ml", category.id(),
                Money.inr(new BigDecimal("300")), Money.inr(new BigDecimal("280")), 5)));
    }

    private static <S> S success(Result<S, ?> result) {
        return result.fold(value -> value, reason -> {
            throw new AssertionError("Expected success but was " + reason);
        });
    }

    private static String uniqueWord() {
        StringBuilder word = new StringBuilder("w");
        for (char c : UUID.randomUUID().toString().replace("-", "").substring(0, 12).toCharArray()) {
            word.append((char) ('a' + Character.digit(c, 16)));
        }
        return word.toString();
    }
}
