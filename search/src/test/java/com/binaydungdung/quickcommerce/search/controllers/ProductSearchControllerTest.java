package com.binaydungdung.quickcommerce.search.controllers;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.search.api.FoundProduct;
import com.binaydungdung.quickcommerce.search.api.ProductSearchPage;
import com.binaydungdung.quickcommerce.search.api.ProductSearchService;
import com.binaydungdung.quickcommerce.search.api.SearchSource;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductSearchController.class)
@AutoConfigureMockMvc(addFilters = false)
class ProductSearchControllerTest {

    private static final UUID STORE_ID = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    private static final ProductId PRODUCT_ID = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final String CACHE_FOR_HALF_A_MINUTE = "max-age=30, public";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private ProductSearchService searchService;

    @Test
    void searchProductsShouldPassTextStoreAndPage() throws Exception {
        when(searchService.searchProducts(any(), any(), any())).thenReturn(new ProductSearchPage(
                List.of(milk(true)), 1, 5, true, SearchSource.SEARCH_INDEX));

        mockMvc.perform(get("/api/v1/products/search").param("q", "amul mlik").param("storeId", STORE_ID.toString())
                        .param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CACHE_FOR_HALF_A_MINUTE))
                .andExpect(jsonPath("$.products[0].id").value(PRODUCT_ID.value().toString()))
                .andExpect(jsonPath("$.products[0].name").value("Taaza Toned Milk"))
                .andExpect(jsonPath("$.products[0].brand").value("Amul"))
                .andExpect(jsonPath("$.products[0].packSize").value("500 ml"))
                .andExpect(jsonPath("$.products[0].mrp.amount").value(29.00))
                .andExpect(jsonPath("$.products[0].price.amount").value(27.50))
                .andExpect(jsonPath("$.products[0].price.currency").value("INR"))
                .andExpect(jsonPath("$.products[0].inStock").value(true))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.hasMore").value(true));

        verify(searchService).searchProducts("amul mlik", new StoreId(STORE_ID), new Paging(1, 5));
    }

    @Test
    void searchProductsWhenNoStoreShouldLeaveOutInStock() throws Exception {
        when(searchService.searchProducts(any(), any(), any())).thenReturn(new ProductSearchPage(
                List.of(milk(null)), 0, 20, false, SearchSource.DATABASE));

        mockMvc.perform(get("/api/v1/products/search").param("q", "milk"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].inStock").doesNotExist());

        verify(searchService).searchProducts("milk", null, new Paging(0, 20));
    }

    @Test
    void searchProductsWhenQueryIsInvalidShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/products/search")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/search").param("q", " ")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/search").param("q", "x".repeat(101))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/search").param("q", "milk").param("storeId", "store-1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/search").param("q", "milk").param("size", "51"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }

    @Test
    void suggestProductsShouldPassTextStoreAndSize() throws Exception {
        when(searchService.suggestProducts(any(), any(), anyInt())).thenReturn(List.of(milk(false)));

        mockMvc.perform(get("/api/v1/products/suggest").param("q", "amul g").param("storeId", STORE_ID.toString())
                        .param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CACHE_FOR_HALF_A_MINUTE))
                .andExpect(jsonPath("$.products[0].name").value("Taaza Toned Milk"))
                .andExpect(jsonPath("$.products[0].inStock").value(false));

        verify(searchService).suggestProducts("amul g", new StoreId(STORE_ID), 3);
    }

    @Test
    void suggestProductsWhenNoSizeShouldAskForEight() throws Exception {
        when(searchService.suggestProducts(any(), isNull(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/products/suggest").param("q", "am"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(0));

        verify(searchService).suggestProducts("am", null, 8);
    }

    @Test
    void suggestProductsWhenQueryIsInvalidShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/products/suggest")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/suggest").param("q", "am").param("size", "21"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }

    private static FoundProduct milk(Boolean inStock) {
        return new FoundProduct(PRODUCT_ID, "Taaza Toned Milk", "Amul", "500 ml", Money.inr(new BigDecimal("29.00")),
                Money.inr(new BigDecimal("27.50")), inStock);
    }
}
