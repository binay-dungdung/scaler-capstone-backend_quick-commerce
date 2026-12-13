package com.binaydungdung.quickcommerce.inventory.controllers;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AvailabilityController.class)
@AutoConfigureMockMvc(addFilters = false)
class AvailabilityControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final ProductId BREAD = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a02"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private InventoryService inventoryService;

    @Test
    void checkAvailabilityShouldReturnBandPerProductAndNeverCache() throws Exception {
        when(inventoryService.checkAvailability(STORE, List.of(MILK, BREAD))).thenReturn(List.of(
                new ProductAvailability(MILK, Availability.FEW_LEFT),
                new ProductAvailability(BREAD, Availability.OUT_OF_STOCK)));

        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", STORE.value())
                        .param("productIds", MILK.value() + "," + BREAD.value()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.products[0].productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.products[0].availability").value("FEW_LEFT"))
                .andExpect(jsonPath("$.products[1].availability").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.products[0].onHand").doesNotExist());
    }

    @Test
    void checkAvailabilityWhenParameterRepeatsShouldAcceptIt() throws Exception {
        when(inventoryService.checkAvailability(STORE, List.of(MILK, BREAD))).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", STORE.value())
                        .param("productIds", MILK.value().toString())
                        .param("productIds", BREAD.value().toString()))
                .andExpect(status().isOk());

        verify(inventoryService).checkAvailability(STORE, List.of(MILK, BREAD));
    }

    @Test
    void checkAvailabilityWhenProductIdsMissingInvalidOrTooManyShouldReturn400() throws Exception {
        String fiftyOne = IntStream.range(0, 51).mapToObj(i -> UUID.randomUUID().toString())
                .collect(Collectors.joining(","));

        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", STORE.value()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", STORE.value()).param("productIds", "milk"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", STORE.value()).param("productIds", fiftyOne))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/stores/{storeId}/availability", "not-a-uuid")
                        .param("productIds", MILK.value().toString()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(inventoryService);
    }
}