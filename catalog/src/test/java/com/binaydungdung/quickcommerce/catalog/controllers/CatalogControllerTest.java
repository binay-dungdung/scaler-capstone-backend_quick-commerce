package com.binaydungdung.quickcommerce.catalog.controllers;

import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.CategoryDetails;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.catalog.api.ProductPage;
import com.binaydungdung.quickcommerce.catalog.api.ProductSummary;
import com.binaydungdung.quickcommerce.catalog.api.TopCategory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CatalogController.class)
@AutoConfigureMockMvc(addFilters = false)
class CatalogControllerTest {

    private static final CategoryId DAIRY = new CategoryId(UUID.fromString("2f1c6a0e-7a43-4b55-9b1e-0d8a51c3f001"));
    private static final CategoryId MILK = new CategoryId(UUID.fromString("2f1c6a0e-7a43-4b55-9b1e-0d8a51c3f002"));
    private static final ProductId PRODUCT_ID = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final ProductSummary TONED_MILK =
            new ProductSummary(PRODUCT_ID, "Taaza Toned Milk", "Amul", "500 ml", rupees("29"), rupees("27.50"));
    private static final String CACHE_FOR_A_MINUTE = "max-age=60, public";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private CatalogService catalogService;

    @Test
    void listCategoriesShouldReturnTree() throws Exception {
        when(catalogService.listCategories()).thenReturn(List.of(
                new TopCategory(DAIRY, "Dairy, Bread and Eggs", List.of(new CategoryDetails(MILK, "Milk", DAIRY)))));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CACHE_FOR_A_MINUTE))
                .andExpect(jsonPath("$.categories[0].id").value(DAIRY.value().toString()))
                .andExpect(jsonPath("$.categories[0].name").value("Dairy, Bread and Eggs"))
                .andExpect(jsonPath("$.categories[0].subcategories[0].id").value(MILK.value().toString()))
                .andExpect(jsonPath("$.categories[0].subcategories[0].name").value("Milk"))
                .andExpect(jsonPath("$.categories[0].subcategories[0].parentId").value(DAIRY.value().toString()));
    }

    @Test
    void listProductsShouldReturnOnePage() throws Exception {
        when(catalogService.listProducts(any(), any()))
                .thenReturn(Optional.of(new ProductPage(List.of(TONED_MILK), 2, 10, true)));

        mockMvc.perform(get("/api/v1/categories/{id}/products", MILK.value()).param("page", "2").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CACHE_FOR_A_MINUTE))
                .andExpect(jsonPath("$.products[0].id").value(PRODUCT_ID.value().toString()))
                .andExpect(jsonPath("$.products[0].name").value("Taaza Toned Milk"))
                .andExpect(jsonPath("$.products[0].brand").value("Amul"))
                .andExpect(jsonPath("$.products[0].packSize").value("500 ml"))
                .andExpect(jsonPath("$.products[0].mrp.amount").value(29.00))
                .andExpect(jsonPath("$.products[0].price.amount").value(27.50))
                .andExpect(jsonPath("$.products[0].price.currency").value("INR"))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.hasMore").value(true));

        verify(catalogService).listProducts(MILK, new Paging(2, 10));
    }

    @Test
    void listProductsWhenNoPageGivenShouldReturnFirstPageOfTwenty() throws Exception {
        when(catalogService.listProducts(any(), any()))
                .thenReturn(Optional.of(new ProductPage(List.of(), 0, 20, false)));

        mockMvc.perform(get("/api/v1/categories/{id}/products", MILK.value())).andExpect(status().isOk());

        verify(catalogService).listProducts(MILK, new Paging(0, 20));
    }

    @Test
    void listProductsWhenCategoryIsUnknownShouldReturn404WithCode() throws Exception {
        when(catalogService.listProducts(any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/categories/{id}/products", MILK.value()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
    }

    @Test
    void listProductsWhenPageOrSizeIsInvalidShouldReturn400() throws Exception {
        String path = "/api/v1/categories/" + MILK.value() + "/products";
        mockMvc.perform(get(path).param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get(path).param("page", "1001")).andExpect(status().isBadRequest());
        mockMvc.perform(get(path).param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get(path).param("size", "51")).andExpect(status().isBadRequest());
        mockMvc.perform(get(path).param("size", "ten")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/categories/not-a-uuid/products")).andExpect(status().isBadRequest());

        verifyNoInteractions(catalogService);
    }

    @Test
    void searchShouldPassTextAndPage() throws Exception {
        when(catalogService.searchProducts(any(), any()))
                .thenReturn(new ProductPage(List.of(TONED_MILK), 0, 5, false));

        mockMvc.perform(get("/api/v1/products/search").param("q", "amul milk").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CACHE_FOR_A_MINUTE))
                .andExpect(jsonPath("$.products[0].name").value("Taaza Toned Milk"))
                .andExpect(jsonPath("$.hasMore").value(false));

        verify(catalogService).searchProducts("amul milk", new Paging(0, 5));
    }

    @Test
    void searchWhenTextIsBlankOrTooLongShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/products/search")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/search").param("q", " ")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/search").param("q", "x".repeat(101))).andExpect(status().isBadRequest());

        verifyNoInteractions(catalogService);
    }

    @Test
    void getProductShouldReturnProduct() throws Exception {
        when(catalogService.findProduct(PRODUCT_ID)).thenReturn(Optional.of(new ProductDetails(PRODUCT_ID,
                "Taaza Toned Milk", null, "Keep refrigerated.", "500 ml", MILK, rupees("29"), rupees("27.50"), 5,
                Instant.parse("2026-12-02T04:30:00Z"))));

        mockMvc.perform(get("/api/v1/products/{id}", PRODUCT_ID.value()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CACHE_FOR_A_MINUTE))
                .andExpect(jsonPath("$.name").value("Taaza Toned Milk"))
                .andExpect(jsonPath("$.brand").doesNotExist())
                .andExpect(jsonPath("$.description").value("Keep refrigerated."))
                .andExpect(jsonPath("$.categoryId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.maxPerOrder").value(5));
    }

    @Test
    void getProductWhenUnknownShouldReturn404WithCode() throws Exception {
        when(catalogService.findProduct(any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/products/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }
}