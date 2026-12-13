package com.binaydungdung.quickcommerce.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.binaydungdung.quickcommerce.search.services.ProductIndex;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Search through the whole app: products and stock go from the catalog and inventory through the outbox and Kafka into
 * Elasticsearch, and searches read it back. The index is updated a moment after each change, so tests wait for it.
 * Every server test shares one index, so each test gives its products a word of its own and searches with it.
 */
class ProductSearchApiTest extends ServerTestBase {

    private static final RequestPostProcessor CATALOG_ADMIN = user("binay").roles("CATALOG_ADMIN");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ElasticsearchClient elasticsearch;
    @Autowired
    private ProductIndex productIndex;

    @Test
    void searchWhenStockArrivesShouldPutInStockProductFirstAndForgiveTypos() throws Exception {
        String word = uniqueWord();
        String category = addCategory("Milk " + word);
        String toned = addProduct("Toned Milk " + word, "Amul", category);
        String gold = addProduct("Gold Milk " + word, "Amul", category);
        String store = addStore();
        mockMvc.perform(receive(store, gold, 3).with(PLATFORM_ADMIN)).andExpect(status().isOk());

        eventually(() -> mockMvc.perform(get("/api/v1/products/search").param("q", "amul mlik " + word)
                        .param("storeId", store))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=30, public"))
                .andExpect(jsonPath("$.products.length()").value(2))
                .andExpect(jsonPath("$.products[0].id").value(gold))
                .andExpect(jsonPath("$.products[0].inStock").value(true))
                .andExpect(jsonPath("$.products[1].id").value(toned))
                .andExpect(jsonPath("$.products[1].inStock").value(false)));
    }

    @Test
    void searchWhenStoreSellsOutShouldMoveProductBack() throws Exception {
        String word = uniqueWord();
        String category = addCategory("Bread " + word);
        String brown = addProduct("Brown Bread " + word, null, category);
        String white = addProduct("White Bread " + word, null, category);
        String store = addStore();
        mockMvc.perform(receive(store, brown, 1).with(PLATFORM_ADMIN)).andExpect(status().isOk());
        mockMvc.perform(receive(store, white, 1).with(PLATFORM_ADMIN)).andExpect(status().isOk());
        eventually(() -> mockMvc.perform(get("/api/v1/products/search").param("q", "bread " + word)
                        .param("storeId", store))
                .andExpect(jsonPath("$.products[0].inStock").value(true))
                .andExpect(jsonPath("$.products[1].inStock").value(true)));

        mockMvc.perform(writeOff(store, brown, 1).with(PLATFORM_ADMIN)).andExpect(status().isOk());

        eventually(() -> mockMvc.perform(get("/api/v1/products/search").param("q", "bread " + word)
                        .param("storeId", store))
                .andExpect(jsonPath("$.products[0].id").value(white))
                .andExpect(jsonPath("$.products[1].id").value(brown))
                .andExpect(jsonPath("$.products[1].inStock").value(false)));
    }

    @Test
    void searchWhenWordMeansTheSameShouldFindProduct() throws Exception {
        String word = uniqueWord();
        String curd = addProduct("Fresh Curd " + word, "Mother Dairy", addCategory("Curd " + word));

        eventually(() -> mockMvc.perform(get("/api/v1/products/search").param("q", "dahi " + word))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(1))
                .andExpect(jsonPath("$.products[0].id").value(curd))
                .andExpect(jsonPath("$.products[0].inStock").doesNotExist()));
    }

    @Test
    void suggestShouldCompleteStartsOfWords() throws Exception {
        String word = uniqueWord();
        String paneer = addProduct("Malai Paneer " + word, "Amul", addCategory("Paneer " + word));

        eventually(() -> mockMvc.perform(get("/api/v1/products/suggest")
                        .param("q", "amul mal " + word.substring(0, 8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(1))
                .andExpect(jsonPath("$.products[0].id").value(paneer))
                .andExpect(jsonPath("$.products[0].name").value("Malai Paneer " + word)));
    }

    @Test
    void rebuildShouldBringBackProductMissingFromIndex() throws Exception {
        String word = uniqueWord();
        String ghee = addProduct("Cow Ghee " + word, "Amul", addCategory("Ghee " + word));
        eventually(() -> mockMvc.perform(get("/api/v1/products/search").param("q", "ghee " + word))
                .andExpect(jsonPath("$.products[0].id").value(ghee)));
        elasticsearch.delete(request -> request.index(productIndex.index()).id(ghee));
        elasticsearch.indices().refresh(request -> request.index(productIndex.index()));
        mockMvc.perform(get("/api/v1/products/search").param("q", "ghee " + word))
                .andExpect(jsonPath("$.products.length()").value(0));

        mockMvc.perform(post("/api/v1/admin/search/index/rebuild").with(PLATFORM_ADMIN))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.index").value(productIndex.index()));

        eventually(() -> mockMvc.perform(get("/api/v1/products/search").param("q", "ghee " + word))
                .andExpect(jsonPath("$.products[0].id").value(ghee)));
    }

    @Test
    void searchIndexStatusShouldBeReadyForAdminsOnly() throws Exception {
        eventually(() -> mockMvc.perform(get("/api/v1/admin/search/index").with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(jsonPath("$.alias").value("products")));

        mockMvc.perform(get("/api/v1/admin/search/index").with(CATALOG_ADMIN))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/search/index/rebuild").with(user("binay").roles("CUSTOMER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void searchWhenNoTextShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/products/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("q"));
        mockMvc.perform(get("/api/v1/products/suggest").param("q", "milk").param("storeId", "store-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void searchShouldNeverNeedToken() throws Exception {
        mockMvc.perform(get("/api/v1/products/search").param("q", uniqueWord()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(0));
        mockMvc.perform(get("/api/v1/products/suggest").param("q", uniqueWord()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(0));
    }

    private String addCategory(String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/categories").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "%s"}""".formatted(name)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String addProduct(String name, String brand, String categoryId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/products").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  %s
                                  "packSize": "500 ml",
                                  "categoryId": "%s",
                                  "mrp": 30,
                                  "price": 28,
                                  "maxPerOrder": 5
                                }""".formatted(name, brand == null ? "" : "\"brand\": \"" + brand + "\",",
                                categoryId)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String addStore() throws Exception {
        StringBuilder hours = new StringBuilder();
        for (String day : new String[]{"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"}) {
            hours.append(hours.isEmpty() ? "" : ", ")
                    .append("{\"day\": \"%s\", \"opensAt\": \"00:00\", \"closesAt\": \"00:00\"}".formatted(day));
        }
        MvcResult result = mockMvc.perform(post("/api/v1/admin/stores").with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Search test store",
                                  "address": "Far away",
                                  "latitude": -61.0,
                                  "longitude": 10.0,
                                  "serviceRadiusMeters": 1000,
                                  "timeZone": "Asia/Kolkata",
                                  "openingHours": [%s]
                                }""".formatted(hours)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static MockHttpServletRequestBuilder receive(String store, String product, int quantity) {
        return post("/api/v1/admin/inventory/receipts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId": "%s", "productId": "%s", "quantity": %d}""".formatted(store, product, quantity));
    }

    private static MockHttpServletRequestBuilder writeOff(String store, String product, int quantity) {
        return post("/api/v1/admin/inventory/write-offs")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId": "%s", "productId": "%s", "quantity": %d, "reason": "DAMAGED"}"""
                        .formatted(store, product, quantity));
    }

    /** Letters only, so search treats it as one word and no other test's product matches it. */
    private static String uniqueWord() {
        StringBuilder word = new StringBuilder("w");
        for (char c : UUID.randomUUID().toString().replace("-", "").substring(0, 12).toCharArray()) {
            word.append((char) ('a' + Character.digit(c, 16)));
        }
        return word.toString();
    }
}
