package com.binaydungdung.quickcommerce.catalog.controllers;

import com.binaydungdung.quickcommerce.catalog.api.AddCategoryCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddCategoryFailure;
import com.binaydungdung.quickcommerce.catalog.api.AddProductCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddProductFailure;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.CategoryDetails;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping, validation and the JSON shape. The admin roles are checked by the server's security rules. */
@WebMvcTest(AdminCatalogController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminCatalogControllerTest {

    private static final CategoryId DAIRY = new CategoryId(UUID.fromString("2f1c6a0e-7a43-4b55-9b1e-0d8a51c3f001"));
    private static final CategoryId MILK = new CategoryId(UUID.fromString("2f1c6a0e-7a43-4b55-9b1e-0d8a51c3f002"));
    private static final ProductId PRODUCT_ID = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private CatalogService catalogService;

    @Test
    void addCategoryShouldReturn201WithCategory() throws Exception {
        when(catalogService.addCategory(any())).thenReturn(Result.success(new CategoryDetails(MILK, "Milk", DAIRY)));

        addCategory("""
                {"name": "Milk", "parentId": "%s"}""".formatted(DAIRY.value()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(MILK.value().toString()))
                .andExpect(jsonPath("$.name").value("Milk"))
                .andExpect(jsonPath("$.parentId").value(DAIRY.value().toString()));

        verify(catalogService).addCategory(new AddCategoryCommand("Milk", DAIRY));
    }

    @Test
    void addCategoryWhenTopLevelShouldReturnNoParent() throws Exception {
        when(catalogService.addCategory(any()))
                .thenReturn(Result.success(new CategoryDetails(DAIRY, "Dairy, Bread and Eggs", null)));

        addCategory("""
                {"name": "Dairy, Bread and Eggs"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentId").doesNotExist());

        verify(catalogService).addCategory(new AddCategoryCommand("Dairy, Bread and Eggs", null));
    }

    @Test
    void addCategoryWhenServiceFailsShouldReturnEachFailuresStatusAndCode() throws Exception {
        String body = """
                {"name": "Milk", "parentId": "%s"}""".formatted(DAIRY.value());

        when(catalogService.addCategory(any())).thenReturn(Result.failure(new AddCategoryFailure.NameTaken("Milk")));
        addCategory(body).andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));

        when(catalogService.addCategory(any())).thenReturn(Result.failure(new AddCategoryFailure.UnknownParent(DAIRY)));
        addCategory(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PARENT_CATEGORY"));

        when(catalogService.addCategory(any()))
                .thenReturn(Result.failure(new AddCategoryFailure.ParentIsSubcategory(DAIRY)));
        addCategory(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PARENT_IS_SUBCATEGORY"));
    }

    @Test
    void addCategoryWhenNameIsBlankTooLongOrMissingShouldReturn400() throws Exception {
        addCategory("""
                {"name": " "}""").andExpect(status().isBadRequest());
        addCategory("""
                {"name": "%s"}""".formatted("x".repeat(101))).andExpect(status().isBadRequest());
        addCategory("{}").andExpect(status().isBadRequest());
        addCategory("""
                {"name": "Milk", "parentId": "not-a-uuid"}""").andExpect(status().isBadRequest());

        verifyNoInteractions(catalogService);
    }

    @Test
    void addProductShouldReturn201WithPublicLocation() throws Exception {
        when(catalogService.addProduct(any())).thenReturn(Result.success(new ProductDetails(PRODUCT_ID,
                "Taaza Toned Milk", "Amul", "Keep refrigerated.", "500 ml", MILK, rupees("29"), rupees("27.50"), 5,
                Instant.parse("2026-12-02T04:30:00Z"))));

        addProduct(validProduct())
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "http://localhost/api/v1/products/" + PRODUCT_ID.value()))
                .andExpect(jsonPath("$.id").value(PRODUCT_ID.value().toString()))
                .andExpect(jsonPath("$.name").value("Taaza Toned Milk"))
                .andExpect(jsonPath("$.brand").value("Amul"))
                .andExpect(jsonPath("$.packSize").value("500 ml"))
                .andExpect(jsonPath("$.categoryId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.mrp.amount").value(29.00))
                .andExpect(jsonPath("$.mrp.currency").value("INR"))
                .andExpect(jsonPath("$.price.amount").value(27.50))
                .andExpect(jsonPath("$.maxPerOrder").value(5))
                .andExpect(jsonPath("$.createdAt").value("2026-12-02T04:30:00Z"));

        verify(catalogService).addProduct(new AddProductCommand("Taaza Toned Milk", "Amul", "Keep refrigerated.",
                "500 ml", MILK, rupees("29.00"), rupees("27.50"), 5));
    }

    @Test
    void addProductWhenServiceFailsShouldReturnEachFailuresCode() throws Exception {
        when(catalogService.addProduct(any())).thenReturn(Result.failure(new AddProductFailure.UnknownCategory(MILK)));
        addProduct(validProduct()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_CATEGORY"));

        when(catalogService.addProduct(any()))
                .thenReturn(Result.failure(new AddProductFailure.PriceAboveMrp(rupees("30"), rupees("29"))));
        addProduct(validProduct()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRICE_ABOVE_MRP"));
    }

    @Test
    void addProductWhenFieldsAreInvalidShouldReturn400() throws Exception {
        addProduct(validProduct().replace("\"name\": \"Taaza Toned Milk\",", "")).andExpect(status().isBadRequest());
        addProduct(validProduct().replace("\"500 ml\"", "\" \"")).andExpect(status().isBadRequest());
        addProduct(validProduct().replace("29.00", "0")).andExpect(status().isBadRequest());
        addProduct(validProduct().replace("27.50", "27.505")).andExpect(status().isBadRequest());
        addProduct(validProduct().replace("29.00", "123456789.00")).andExpect(status().isBadRequest());
        addProduct(validProduct().replace("\"maxPerOrder\": 5", "\"maxPerOrder\": 0"))
                .andExpect(status().isBadRequest());
        addProduct(validProduct().replace("\"maxPerOrder\": 5", "\"maxPerOrder\": 51"))
                .andExpect(status().isBadRequest());
        addProduct(validProduct().replace("\"categoryId\": \"" + MILK.value() + "\",", ""))
                .andExpect(status().isBadRequest());
        addProduct(validProduct().replace("\"Amul\"", "\"" + "x".repeat(101) + "\""))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(catalogService);
    }

    @Test
    void addProductWhenBrandAndDescriptionMissingShouldSucceed() throws Exception {
        when(catalogService.addProduct(any())).thenReturn(Result.success(new ProductDetails(PRODUCT_ID,
                "Taaza Toned Milk", null, null, "500 ml", MILK, rupees("29"), rupees("27.50"), 5,
                Instant.parse("2026-12-02T04:30:00Z"))));

        addProduct(validProduct().replace("\"brand\": \"Amul\",", "")
                .replace("\"description\": \"Keep refrigerated.\",", ""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.brand").doesNotExist())
                .andExpect(jsonPath("$.description").doesNotExist());

        verify(catalogService).addProduct(new AddProductCommand("Taaza Toned Milk", null, null, "500 ml", MILK,
                rupees("29"), rupees("27.50"), 5));
    }

    private ResultActions addCategory(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/categories").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions addProduct(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/products").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String validProduct() {
        return """
                {
                  "name": "Taaza Toned Milk",
                  "brand": "Amul",
                  "description": "Keep refrigerated.",
                  "packSize": "500 ml",
                  "categoryId": "%s",
                  "mrp": 29.00,
                  "price": 27.50,
                  "maxPerOrder": 5
                }""".formatted(MILK.value());
    }
}