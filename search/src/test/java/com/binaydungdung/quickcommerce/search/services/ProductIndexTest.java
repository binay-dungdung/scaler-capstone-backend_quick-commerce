package com.binaydungdung.quickcommerce.search.services;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.search.configs.SearchProperties;
import com.binaydungdung.quickcommerce.search.models.IndexedProduct;
import com.binaydungdung.quickcommerce.search.testing.TestElasticsearch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The index against a real Elasticsearch. Each test writes to an index of its own, so tests never see each other. */
class ProductIndexTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");
    private static final UUID STORE = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    private static final UUID OTHER_STORE = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b12");

    private static RestClient restClient;
    private static ElasticsearchClient client;

    private ProductIndex index;

    @BeforeAll
    static void connect() {
        restClient = RestClient.builder(HttpHost.create(TestElasticsearch.uri())).build();
        client = new ElasticsearchClient(new RestClientTransport(restClient, new JacksonJsonpMapper()));
    }

    @AfterAll
    static void disconnect() throws IOException {
        restClient.close();
    }

    @BeforeEach
    void createIndex() throws IOException {
        String name = "test-" + UUID.randomUUID().toString().substring(0, 8);
        index = new ProductIndex(client, new ObjectMapper(), new SearchProperties.Index(true, name, 1, 0, null));
        index.createIfMissing();
        index.moveAliasHere();
    }

    @Test
    void searchWhenWordHasTypoShouldFindProduct() throws IOException {
        ProductChanged milk = product("Taaza Toned Milk", "Amul", "Milk", 0, true);
        index.write(milk);
        refresh();

        assertThat(names(index.search("amul mlik", null, 0, 10))).containsExactly("Taaza Toned Milk");
    }

    @Test
    void searchWhenWordMeansTheSameShouldFindProduct() throws IOException {
        index.write(product("Fresh Curd", "Mother Dairy", "Curd", 0, true));
        index.write(product("Malai Paneer", "Amul", "Paneer", 0, true));
        refresh();

        assertThat(names(index.search("dahi", null, 0, 10))).containsExactly("Fresh Curd");
        assertThat(names(index.search("cottage cheese", null, 0, 10))).containsExactly("Malai Paneer");
    }

    @Test
    void searchWhenWordsAreStartsOfWordsShouldFindProduct() throws IOException {
        index.write(product("Taaza Toned Milk", "Amul", "Milk", 0, true));
        index.write(product("Fresh Curd", "Mother Dairy", "Curd", 0, true));
        refresh();

        assertThat(names(index.search("amu mil", null, 0, 10))).containsExactly("Taaza Toned Milk");
    }

    @Test
    void searchWhenWordIsCategoryNameShouldFindProduct() throws IOException {
        index.write(product("Classic Salted", "Lays", "Chips", 0, true));
        refresh();

        assertThat(names(index.search("chips", null, 0, 10))).containsExactly("Classic Salted");
    }

    @Test
    void searchWhenStoreIsGivenShouldPutItsInStockProductsFirst() throws IOException {
        ProductChanged toned = product("Taaza Toned Milk", "Amul", "Milk", 0, true);
        ProductChanged gold = product("Gold Full Cream Milk", "Amul", "Milk", 0, true);
        index.write(List.of(toned, gold), List.of(stock(gold, STORE, true, 1), stock(toned, OTHER_STORE, true, 1)));
        refresh();

        List<IndexedProduct> found = index.search("milk", STORE, 0, 10);

        assertThat(names(found)).containsExactly("Gold Full Cream Milk", "Taaza Toned Milk");
        assertThat(found.get(0).inStockAt(STORE)).isTrue();
        assertThat(found.get(1).inStockAt(STORE)).isFalse();
    }

    @Test
    void searchShouldReadPagesWithoutRepeats() throws IOException {
        for (int i = 1; i <= 5; i++) {
            index.write(product("Milk Pack " + i, "Amul", "Milk", 0, true));
        }
        refresh();

        List<String> first = names(index.search("milk", null, 0, 3));
        List<String> second = names(index.search("milk", null, 3, 3));

        assertThat(first).hasSize(3);
        assertThat(second).hasSize(2).doesNotContainAnyElementsOf(first);
    }

    @Test
    void searchShouldSkipInactiveProducts() throws IOException {
        index.write(product("Old Toned Milk", "Amul", "Milk", 0, false));
        refresh();

        assertThat(index.search("milk", null, 0, 10)).isEmpty();
    }

    @Test
    void searchWhenOnlyStockIsKnownShouldNotFindProduct() throws IOException {
        ProductChanged milk = product("Taaza Toned Milk", "Amul", "Milk", 0, true);
        index.write(stock(milk, STORE, true, 1));
        refresh();

        assertThat(index.search("milk", STORE, 0, 10)).isEmpty();

        index.write(milk);
        refresh();

        List<IndexedProduct> found = index.search("milk", STORE, 0, 10);
        assertThat(names(found)).containsExactly("Taaza Toned Milk");
        assertThat(found.get(0).inStockAt(STORE)).isTrue();
    }

    @Test
    void writeWhenProductVersionIsNotNewerShouldKeepNewerProduct() throws IOException {
        UUID id = UUID.randomUUID();
        index.write(product(id, "Toned Milk 1 litre", 2));
        index.write(product(id, "Toned Milk 500 ml", 1));
        index.write(product(id, "Toned Milk half litre", 2));
        refresh();

        assertThat(names(index.search("toned", null, 0, 10))).containsExactly("Toned Milk 1 litre");
    }

    @Test
    void writeWhenStockVersionIsNotNewerShouldKeepNewerStock() throws IOException {
        ProductChanged milk = product("Taaza Toned Milk", "Amul", "Milk", 0, true);
        index.write(milk);
        index.write(stock(milk, STORE, false, 5));
        index.write(stock(milk, STORE, true, 4));
        index.write(stock(milk, STORE, true, 5));
        refresh();

        assertThat(index.search("milk", STORE, 0, 10).get(0).inStockAt(STORE)).isFalse();
    }

    @Test
    void writeWhenStoreRunsOutShouldKeepOtherStores() throws IOException {
        ProductChanged milk = product("Taaza Toned Milk", "Amul", "Milk", 0, true);
        index.write(List.of(milk), List.of(stock(milk, STORE, true, 0), stock(milk, OTHER_STORE, true, 0)));
        index.write(stock(milk, STORE, false, 1));
        refresh();

        IndexedProduct found = index.search("milk", null, 0, 10).get(0);
        assertThat(found.inStockAt(STORE)).isFalse();
        assertThat(found.inStockAt(OTHER_STORE)).isTrue();
    }

    @Test
    void searchShouldReturnPricesAndPackSize() throws IOException {
        ProductChanged milk = product("Taaza Toned Milk", "Amul", "Milk", 0, true);
        index.write(milk);
        refresh();

        IndexedProduct found = index.search("milk", null, 0, 10).get(0);

        assertThat(found.productId()).isEqualTo(milk.productId());
        assertThat(found.brand()).isEqualTo("Amul");
        assertThat(found.packSize()).isEqualTo("500 ml");
        assertThat(found.mrp()).isEqualByComparingTo("29.00");
        assertThat(found.price()).isEqualByComparingTo("27.50");
        assertThat(found.currency()).isEqualTo("INR");
    }

    @Test
    void suggestWhenTextStartsWordsShouldFindProduct() throws IOException {
        index.write(product("Gold Full Cream Milk", "Amul", "Milk", 0, true));
        index.write(product("Fresh Curd", "Mother Dairy", "Curd", 0, true));
        refresh();

        assertThat(names(index.suggest("amul g", null, 5))).containsExactly("Gold Full Cream Milk");
        assertThat(names(index.suggest("gold full c", null, 5))).containsExactly("Gold Full Cream Milk");
        assertThat(names(index.suggest("fr", null, 5))).containsExactly("Fresh Curd");
    }

    @Test
    void moveAliasHereShouldTakeAliasFromOlderIndex() throws IOException {
        String name = "test-" + UUID.randomUUID().toString().substring(0, 8);
        client.indices().create(request -> request.index(name + "-v0")
                .aliases(name, alias -> alias));
        ProductIndex current = new ProductIndex(client, new ObjectMapper(),
                new SearchProperties.Index(true, name, 1, 0, null));
        current.createIfMissing();

        assertThat(current.aliasIsHere()).isFalse();

        current.moveAliasHere();

        assertThat(current.aliasIsHere()).isTrue();
        assertThat(client.indices().getAlias(request -> request.name(name)).result().keySet())
                .containsExactly(name + "-v" + ProductIndex.VERSION);
    }

    @Test
    void createIfMissingWhenIndexExistsShouldKeepItsDocuments() throws IOException {
        index.write(product("Taaza Toned Milk", "Amul", "Milk", 0, true));
        refresh();
        ProductIndex again = new ProductIndex(client, new ObjectMapper(),
                new SearchProperties.Index(true, index.alias(), 1, 0, null));

        again.createIfMissing();

        assertThat(again.search("milk", null, 0, 10)).hasSize(1);
    }

    @Test
    void synonymsShouldLeaveOutCommentsAndBlankLines() throws IOException {
        List<String> synonyms = ProductIndex.synonyms();

        assertThat(synonyms).contains("curd, dahi, yogurt, yoghurt");
        assertThat(synonyms).noneMatch(line -> line.isBlank() || line.startsWith("#"));
    }

    private void refresh() throws IOException {
        client.indices().refresh(request -> request.index(index.index()));
    }

    private static List<String> names(List<IndexedProduct> products) {
        return products.stream().map(IndexedProduct::name).toList();
    }

    private static ProductChanged product(String name, String brand, String category, long version,
                                          boolean active) {
        return product(UUID.randomUUID(), name, brand, category, version, active);
    }

    private static ProductChanged product(UUID id, String name, long version) {
        return product(id, name, "Amul", "Milk", version, true);
    }

    private static ProductChanged product(UUID id, String name, String brand, String category, long version,
                                          boolean active) {
        return new ProductChanged(UUID.randomUUID(), NOW, id, Optional.empty(), id, version, name, brand, null,
                "500 ml", UUID.randomUUID(), category, UUID.randomUUID(), "Dairy and Snacks",
                new BigDecimal("29.00"), new BigDecimal("27.50"), "INR", 5, active, NOW);
    }

    private static InStockChanged stock(ProductChanged product, UUID storeId, boolean inStock, long version) {
        return InStockChanged.of(storeId, product.productId(), inStock, version, NOW);
    }
}
