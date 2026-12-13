package com.binaydungdung.quickcommerce.inventory;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationItem;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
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

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Inventory endpoints through the whole app: security rules, error bodies, the real database and the real store and
 * catalog modules. Every test adds its own store, far from the stores other tests look for, and its own product.
 */
class InventoryApiTest extends ServerTestBase {

    private static final RequestPostProcessor STORE_OPERATOR = user("binay").roles("STORE_OPERATOR");
    private static final RequestPostProcessor CATALOG_ADMIN = user("binay").roles("CATALOG_ADMIN");
    private static final String ADMIN_ID = "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InventoryService inventoryService;

    @Test
    void receiveStockShouldShowAsAvailableToCustomers() throws Exception {
        String store = addStore();
        String milk = addProduct("Toned Milk");
        RequestPostProcessor operator = operatorOf(store);

        mockMvc.perform(receive(store, milk, 6).with(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(6))
                .andExpect(jsonPath("$.reserved").value(0))
                .andExpect(jsonPath("$.available").value(6));

        mockMvc.perform(availability(store, milk))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.products[0].productId").value(milk))
                .andExpect(jsonPath("$.products[0].availability").value("IN_STOCK"));

        mockMvc.perform(writeOff(store, milk, 1, "DAMAGED").with(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(5));
        mockMvc.perform(availability(store, milk))
                .andExpect(jsonPath("$.products[0].availability").value("FEW_LEFT"));
    }

    @Test
    void writeOffStockWhenUnitsAreHeldShouldRefuse() throws Exception {
        String store = addStore();
        String milk = addProduct("Curd");
        mockMvc.perform(receive(store, milk, 2).with(PLATFORM_ADMIN)).andExpect(status().isOk());

        assertThat(inventoryService.reserveStock(new ReserveStockCommand(new StoreId(UUID.fromString(store)),
                List.of(new ReservationItem(new ProductId(UUID.fromString(milk)), 2)), Duration.ofMinutes(15)))
                .isSuccess()).isTrue();

        mockMvc.perform(availability(store, milk))
                .andExpect(jsonPath("$.products[0].availability").value("OUT_OF_STOCK"));
        RequestPostProcessor operator = operatorOf(store);
        mockMvc.perform(writeOff(store, milk, 1, "LOST").with(operator))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_ENOUGH_STOCK"));
        mockMvc.perform(get("/api/v1/admin/inventory/stock").with(operator)
                        .param("storeId", store).param("productId", milk))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(2))
                .andExpect(jsonPath("$.reserved").value(2))
                .andExpect(jsonPath("$.available").value(0));
    }

    @Test
    void listMovementsShouldShowWhoReceivedAndWroteOff() throws Exception {
        String store = addStore();
        String milk = addProduct("Buttermilk");
        mockMvc.perform(receive(store, milk, 5).with(PLATFORM_ADMIN)).andExpect(status().isOk());
        mockMvc.perform(writeOff(store, milk, 1, "EXPIRED").with(PLATFORM_ADMIN)).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/inventory/movements").with(operatorOf(store))
                        .param("storeId", store).param("productId", milk))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.movements.length()").value(2))
                .andExpect(jsonPath("$.movements[0].kind").value("WRITTEN_OFF"))
                .andExpect(jsonPath("$.movements[0].writeOffReason").value("EXPIRED"))
                .andExpect(jsonPath("$.movements[0].recordedBy").value(ADMIN_ID))
                .andExpect(jsonPath("$.movements[1].kind").value("RECEIVED"))
                .andExpect(jsonPath("$.movements[1].quantity").value(5))
                .andExpect(jsonPath("$.movements[1].recordedBy").value(ADMIN_ID))
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(get("/api/v1/admin/inventory/movements").with(operatorOf(addStore()))
                        .param("storeId", store).param("productId", milk))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(get("/api/v1/admin/inventory/movements").with(CATALOG_ADMIN)
                        .param("storeId", store).param("productId", milk))
                .andExpect(status().isForbidden());
    }

    @Test
    void receiveStockWhenStoreOrProductUnknownShouldRefuse() throws Exception {
        String store = addStore();
        String milk = addProduct("Paneer");

        mockMvc.perform(receive(UUID.randomUUID().toString(), milk, 1).with(PLATFORM_ADMIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_STORE"));
        mockMvc.perform(receive(store, UUID.randomUUID().toString(), 1).with(PLATFORM_ADMIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PRODUCT"));
        mockMvc.perform(get("/api/v1/admin/inventory/stock").with(PLATFORM_ADMIN)
                        .param("storeId", store).param("productId", milk))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STOCK_NOT_FOUND"));
    }

    @Test
    void inventoryEndpointsWhenFieldsAreInvalidShouldListThem() throws Exception {
        mockMvc.perform(receive(UUID.randomUUID().toString(), UUID.randomUUID().toString(), 0).with(PLATFORM_ADMIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("quantity"));
        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", UUID.randomUUID()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void inventoryEndpointsWhenNotStoreStaffShouldReturn403() throws Exception {
        String store = UUID.randomUUID().toString();
        String product = UUID.randomUUID().toString();

        mockMvc.perform(receive(store, product, 1))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        for (String role : new String[]{"CUSTOMER", "RIDER", "CATALOG_ADMIN", "CAMPAIGN_MANAGER"}) {
            RequestPostProcessor caller = user("binay").roles(role);
            mockMvc.perform(receive(store, product, 1).with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(writeOff(store, product, 1, "DAMAGED").with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/admin/inventory/stock").with(caller)
                            .param("storeId", store).param("productId", product))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void inventoryEndpointsWhenOperatorDoesNotRunStoreShouldReturn403() throws Exception {
        String store = addStore();
        String otherStore = addStore();
        String milk = addProduct("Lassi");
        RequestPostProcessor operator = operatorOf(store);
        mockMvc.perform(receive(otherStore, milk, 4).with(PLATFORM_ADMIN)).andExpect(status().isOk());

        mockMvc.perform(receive(otherStore, milk, 1).with(operator))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(writeOff(otherStore, milk, 1, "DAMAGED").with(operator))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(get("/api/v1/admin/inventory/stock").with(operator)
                        .param("storeId", otherStore).param("productId", milk))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(get("/api/v1/admin/inventory/stock").with(PLATFORM_ADMIN)
                        .param("storeId", otherStore).param("productId", milk))
                .andExpect(jsonPath("$.onHand").value(4));

        mockMvc.perform(receive(store, milk, 2).with(operator)).andExpect(status().isOk());
    }

    @Test
    void adminPathsWhenStoreOperatorShouldReturn403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/stores/{id}", UUID.randomUUID()).with(STORE_OPERATOR))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/categories").with(STORE_OPERATOR)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Fruits\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void checkAvailabilityShouldNeverNeedToken() throws Exception {
        mockMvc.perform(availability(UUID.randomUUID().toString(), UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].availability").value("OUT_OF_STOCK"));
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
                                  "name": "Inventory test store",
                                  "address": "Far away",
                                  "latitude": -60.0,
                                  "longitude": 10.0,
                                  "serviceRadiusMeters": 1000,
                                  "timeZone": "Asia/Kolkata",
                                  "openingHours": [%s]
                                }""".formatted(hours)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String addProduct(String name) throws Exception {
        MvcResult category = mockMvc.perform(post("/api/v1/admin/categories").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Dairy %s\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult product = mockMvc.perform(post("/api/v1/admin/products").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "packSize": "500 ml",
                                  "categoryId": "%s",
                                  "mrp": 30,
                                  "price": 28,
                                  "maxPerOrder": 5
                                }""".formatted(name, JsonPath.read(category.getResponse().getContentAsString(),
                                "$.id"))))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(product.getResponse().getContentAsString(), "$.id");
    }

    private static MockHttpServletRequestBuilder receive(String store, String product, int quantity) {
        return post("/api/v1/admin/inventory/receipts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId": "%s", "productId": "%s", "quantity": %d}""".formatted(store, product, quantity));
    }

    private static MockHttpServletRequestBuilder writeOff(String store, String product, int quantity,
                                                          String reason) {
        return post("/api/v1/admin/inventory/write-offs")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId": "%s", "productId": "%s", "quantity": %d, "reason": "%s"}"""
                        .formatted(store, product, quantity, reason));
    }

    private static MockHttpServletRequestBuilder availability(String store, String product) {
        return get("/api/v1/stores/{storeId}/availability", store).param("productIds", product);
    }
}