package com.binaydungdung.quickcommerce;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cart endpoints through the whole app: security rules, error bodies, the real database and the real store, catalog
 * and inventory modules. A customer is a user whose name is a new account id, as the access token's subject would be.
 * Every test adds its own stores, far from the stores other tests look for, and its own products.
 */
class CartApiTest extends ServerTestBase {

    private static final RequestPostProcessor PLATFORM_ADMIN = user("binay").roles("PLATFORM_ADMIN");
    private static final RequestPostProcessor CATALOG_ADMIN = user("binay").roles("CATALOG_ADMIN");
    private static final RequestPostProcessor STORE_OPERATOR = user("binay").roles("STORE_OPERATOR");

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aCustomerFillsTheCartAndSeesWhatTheStoreHas() throws Exception {
        RequestPostProcessor binay = newCustomer();
        String store = addStore();
        String milk = addProduct("Toned Milk", "28", 5);
        String bread = addProduct("Brown Bread", "45", 3);
        receive(store, milk, 3);

        mockMvc.perform(setQuantity(milk, store, 2).with(binay))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.storeId").value(store))
                .andExpect(jsonPath("$.items[0].productId").value(milk))
                .andExpect(jsonPath("$.items[0].name").value("Toned Milk"))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].maxPerOrder").value(5))
                .andExpect(jsonPath("$.items[0].lineTotal.amount").value(56.00))
                .andExpect(jsonPath("$.items[0].availability").value("FEW_LEFT"))
                .andExpect(jsonPath("$.total.amount").value(56.00))
                .andExpect(jsonPath("$.hasUnavailableItems").value(false));
        mockMvc.perform(setQuantity(milk, store, 2).with(binay))
                .andExpect(jsonPath("$.items[0].quantity").value(2));

        mockMvc.perform(setQuantity(bread, store, 1).with(binay)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/cart").with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].productId").value(bread))
                .andExpect(jsonPath("$.items[1].availability").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.total.amount").value(56.00))
                .andExpect(jsonPath("$.pricesChanged").value(false))
                .andExpect(jsonPath("$.hasUnavailableItems").value(true));
    }

    @Test
    void aCustomerSeesOnlyTheirOwnCart() throws Exception {
        RequestPostProcessor binay = newCustomer();
        String store = addStore();
        String milk = addProduct("Curd", "35", 5);
        mockMvc.perform(setQuantity(milk, store, 1).with(binay)).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/cart").with(newCustomer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").isEmpty())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total.amount").value(0.00));
    }

    @Test
    void theCartMovesToAnotherStoreWithItsItems() throws Exception {
        RequestPostProcessor binay = newCustomer();
        String firstStore = addStore();
        String secondStore = addStore();
        String milk = addProduct("Paneer", "90", 5);
        String eggs = addProduct("Eggs", "60", 5);
        receive(firstStore, milk, 10);
        receive(secondStore, eggs, 10);
        mockMvc.perform(setQuantity(milk, firstStore, 1).with(binay)).andExpect(status().isOk());

        mockMvc.perform(setQuantity(eggs, secondStore, 1).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(secondStore))
                .andExpect(jsonPath("$.items[0].productId").value(milk))
                .andExpect(jsonPath("$.items[0].availability").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.items[1].availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.total.amount").value(60.00));
    }

    @Test
    void unknownStoresAndProductsAndTooManyUnitsAreRefused() throws Exception {
        RequestPostProcessor binay = newCustomer();
        String store = addStore();
        String milk = addProduct("Butter", "56", 2);

        mockMvc.perform(setQuantity(milk, UUID.randomUUID().toString(), 1).with(binay))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNKNOWN_STORE"));
        mockMvc.perform(setQuantity(UUID.randomUUID().toString(), store, 1).with(binay))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PRODUCT"));
        mockMvc.perform(setQuantity(milk, store, 3).with(binay))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ABOVE_MAX_PER_ORDER"));
        mockMvc.perform(setQuantity(milk, store, 0).with(binay))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("quantity"));
        mockMvc.perform(get("/api/v1/cart").with(binay))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void itemsCanBeRemovedAndTheCartEmptied() throws Exception {
        RequestPostProcessor binay = newCustomer();
        String store = addStore();
        String milk = addProduct("Ghee", "650", 2);
        String eggs = addProduct("Brown Eggs", "80", 2);
        mockMvc.perform(setQuantity(milk, store, 1).with(binay)).andExpect(status().isOk());
        mockMvc.perform(setQuantity(eggs, store, 1).with(binay)).andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/cart/items/{productId}", milk).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(eggs));
        mockMvc.perform(delete("/api/v1/cart/items/{productId}", milk).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(delete("/api/v1/cart").with(binay)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/cart").with(binay))
                .andExpect(jsonPath("$.storeId").isEmpty())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void theCartIsForCustomersOnly() throws Exception {
        String product = UUID.randomUUID().toString();
        String store = UUID.randomUUID().toString();

        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        for (String role : new String[]{"RIDER", "STORE_OPERATOR", "CATALOG_ADMIN", "CAMPAIGN_MANAGER",
                "PLATFORM_ADMIN"}) {
            RequestPostProcessor caller = user(UUID.randomUUID().toString()).roles(role);
            mockMvc.perform(get("/api/v1/cart").with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(setQuantity(product, store, 1).with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/v1/cart/items/{productId}", product).with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/v1/cart").with(caller)).andExpect(status().isForbidden());
        }
    }

    /** A customer as the access token would make one: the name is the account id. */
    private static RequestPostProcessor newCustomer() {
        return user(UUID.randomUUID().toString()).roles("CUSTOMER");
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
                                  "name": "Cart test store",
                                  "address": "Far away",
                                  "latitude": -65.0,
                                  "longitude": 20.0,
                                  "serviceRadiusMeters": 1000,
                                  "timeZone": "Asia/Kolkata",
                                  "openingHours": [%s]
                                }""".formatted(hours)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String addProduct(String name, String price, int maxPerOrder) throws Exception {
        MvcResult category = mockMvc.perform(post("/api/v1/admin/categories").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Cart %s\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult product = mockMvc.perform(post("/api/v1/admin/products").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "packSize": "500 g",
                                  "categoryId": "%s",
                                  "mrp": %s,
                                  "price": %s,
                                  "maxPerOrder": %d
                                }""".formatted(name, JsonPath.read(category.getResponse().getContentAsString(),
                                "$.id"), price, price, maxPerOrder)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(product.getResponse().getContentAsString(), "$.id");
    }

    private void receive(String store, String product, int quantity) throws Exception {
        mockMvc.perform(post("/api/v1/admin/inventory/receipts").with(STORE_OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"storeId": "%s", "productId": "%s", "quantity": %d}"""
                                .formatted(store, product, quantity)))
                .andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder setQuantity(String product, String store, int quantity) {
        return put("/api/v1/cart/items/{productId}", product)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId": "%s", "quantity": %d}""".formatted(store, quantity));
    }
}