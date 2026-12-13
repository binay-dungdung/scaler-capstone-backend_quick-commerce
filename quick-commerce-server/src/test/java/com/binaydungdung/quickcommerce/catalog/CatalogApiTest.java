package com.binaydungdung.quickcommerce.catalog;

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

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Catalog endpoints through the whole app: security rules, error bodies and the real database. Every server test
 * shares one database, so each test gives its categories and products a word of its own.
 */
class CatalogApiTest extends ServerTestBase {

    private static final RequestPostProcessor CATALOG_ADMIN = user("binay").roles("CATALOG_ADMIN");
    private static final RequestPostProcessor PLATFORM_ADMIN = user("binay").roles("PLATFORM_ADMIN");

    @Autowired
    private MockMvc mockMvc;

    @Test
    void addProductWhenCatalogAdminShouldBeBrowsableAndSearchable() throws Exception {
        String word = uniqueWord();
        String dairy = addCategory("Dairy " + word, null, CATALOG_ADMIN);
        String milk = addCategory("Milk " + word, dairy, CATALOG_ADMIN);

        MvcResult added = mockMvc.perform(addProduct("Toned Milk " + word, milk, "29.00", "27.50")
                        .with(CATALOG_ADMIN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.price.amount").value(27.50))
                .andReturn();
        String productId = JsonPath.read(added.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=60, public"))
                .andExpect(jsonPath("$.categories[?(@.id == '%s')].subcategories[0].id".formatted(dairy))
                        .value(milk));
        mockMvc.perform(get("/api/v1/categories/{id}/products", dairy))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].id").value(productId))
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(get("/api/v1/products/search").param("q", "toned " + word))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(1))
                .andExpect(jsonPath("$.products[0].id").value(productId));
        mockMvc.perform(get(added.getResponse().getHeader(HttpHeaders.LOCATION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Toned Milk " + word))
                .andExpect(jsonPath("$.mrp.amount").value(29.00))
                .andExpect(jsonPath("$.mrp.currency").value("INR"))
                .andExpect(jsonPath("$.maxPerOrder").value(5));
    }

    @Test
    void addCategoryWhenPlatformAdminShouldSucceed() throws Exception {
        String word = uniqueWord();
        String snacks = addCategory("Snacks " + word, null, PLATFORM_ADMIN);

        mockMvc.perform(addProduct("Chips " + word, snacks, "20", "20").with(PLATFORM_ADMIN))
                .andExpect(status().isCreated());
    }

    @Test
    void addCategoryWhenNotCatalogOrPlatformAdminShouldReturn403() throws Exception {
        String body = """
                {"name": "Fruits %s"}""".formatted(uniqueWord());

        mockMvc.perform(post("/api/v1/admin/categories").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        for (String role : new String[]{"CUSTOMER", "STORE_OPERATOR", "CAMPAIGN_MANAGER"}) {
            mockMvc.perform(post("/api/v1/admin/categories").with(user("binay").roles(role))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
            mockMvc.perform(addProduct("Apple", UUID.randomUUID().toString(), "10", "10")
                            .with(user("binay").roles(role)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void adminPathsWhenCatalogAdminShouldReturn403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/stores/8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11").with(CATALOG_ADMIN))
                .andExpect(status().isForbidden());
    }

    @Test
    void addCategoryWhenNameIsTakenShouldReturn409() throws Exception {
        String name = "Bakery " + uniqueWord();
        addCategory(name, null, CATALOG_ADMIN);

        mockMvc.perform(post("/api/v1/admin/categories").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "%s"}""".formatted(name.toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
    }

    @Test
    void addProductWhenPriceAboveMrpShouldRefuse() throws Exception {
        String category = addCategory("Beverages " + uniqueWord(), null, CATALOG_ADMIN);

        mockMvc.perform(addProduct("Cola", category, "40", "45").with(CATALOG_ADMIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRICE_ABOVE_MRP"));
    }

    @Test
    void addProductWhenFieldsAreInvalidShouldListThem() throws Exception {
        mockMvc.perform(addProduct("Cola", UUID.randomUUID().toString(), "40.123", "45").with(CATALOG_ADMIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("mrp"));
    }

    @Test
    void catalogWhenCategoryOrProductIsUnknownShouldReturn404() throws Exception {
        mockMvc.perform(get("/api/v1/categories/{id}/products", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/products/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    @Test
    void searchWhenNoTextShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/products/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("q"));
    }

    @Test
    void catalogShouldNeverNeedToken() throws Exception {
        mockMvc.perform(get("/api/v1/products/search").param("q", uniqueWord()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(0));
    }

    private String addCategory(String name, String parentId, RequestPostProcessor admin) throws Exception {
        String body = parentId == null
                ? """
                {"name": "%s"}""".formatted(name)
                : """
                {"name": "%s", "parentId": "%s"}""".formatted(name, parentId);
        MvcResult result = mockMvc.perform(post("/api/v1/admin/categories").with(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static MockHttpServletRequestBuilder addProduct(String name, String categoryId, String mrp,
                                                            String price) {
        return post("/api/v1/admin/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "name": "%s",
                          "packSize": "500 ml",
                          "categoryId": "%s",
                          "mrp": %s,
                          "price": %s,
                          "maxPerOrder": 5
                        }""".formatted(name, categoryId, mrp, price));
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