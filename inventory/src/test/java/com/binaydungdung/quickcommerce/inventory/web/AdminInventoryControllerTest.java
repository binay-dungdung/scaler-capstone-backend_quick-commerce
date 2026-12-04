package com.binaydungdung.quickcommerce.inventory.web;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.StockLevel;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffFailure;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffStockCommand;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping, validation and the JSON shape. The roles are checked by the server's security rules. */
@WebMvcTest(AdminInventoryController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminInventoryControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private InventoryService inventoryService;

    @Test
    void receivingStockAnswersWithTheNewCounts() throws Exception {
        when(inventoryService.receiveStock(any())).thenReturn(Result.success(new StockLevel(STORE, MILK, 30, 4, 26)));

        receive(stockBody(24))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.onHand").value(30))
                .andExpect(jsonPath("$.reserved").value(4))
                .andExpect(jsonPath("$.available").value(26));

        verify(inventoryService).receiveStock(new ReceiveStockCommand(STORE, MILK, 24));
    }

    @Test
    void anUnknownStoreOrProductIs400WithItsOwnCode() throws Exception {
        when(inventoryService.receiveStock(any()))
                .thenReturn(Result.failure(new ReceiveStockFailure.UnknownStore(STORE)));
        receive(stockBody(24)).andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNKNOWN_STORE"));

        when(inventoryService.receiveStock(any()))
                .thenReturn(Result.failure(new ReceiveStockFailure.UnknownProduct(MILK)));
        receive(stockBody(24)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PRODUCT"));
    }

    @Test
    void invalidReceiptsAre400() throws Exception {
        receive(stockBody(0)).andExpect(status().isBadRequest());
        receive(stockBody(100_001)).andExpect(status().isBadRequest());
        receive("""
                {"storeId": "%s", "quantity": 1}""".formatted(STORE.value())).andExpect(status().isBadRequest());
        receive("""
                {"storeId": "not-a-uuid", "productId": "%s", "quantity": 1}""".formatted(MILK.value()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(inventoryService);
    }

    @Test
    void writingOffStockPassesTheReason() throws Exception {
        when(inventoryService.writeOffStock(any())).thenReturn(Result.success(new StockLevel(STORE, MILK, 8, 0, 8)));

        writeOff(writeOffBody(2, "EXPIRED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(8));

        verify(inventoryService).writeOffStock(new WriteOffStockCommand(STORE, MILK, 2, WriteOffReason.EXPIRED));
    }

    @Test
    void writingOffMoreThanIsAvailableIs409() throws Exception {
        when(inventoryService.writeOffStock(any())).thenReturn(Result.failure(new WriteOffFailure.NotEnoughStock(1)));

        writeOff(writeOffBody(2, "DAMAGED"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ENOUGH_STOCK"))
                .andExpect(jsonPath("$.detail").value("Only 1 units are available to write off"));
    }

    @Test
    void aWriteOffNeedsAKnownReason() throws Exception {
        writeOff(writeOffBody(2, "STOLEN")).andExpect(status().isBadRequest());
        writeOff(stockBody(2)).andExpect(status().isBadRequest());

        verifyNoInteractions(inventoryService);
    }

    @Test
    void aStoresStockOfAProductIsShown() throws Exception {
        when(inventoryService.findStockLevel(STORE, MILK))
                .thenReturn(Optional.of(new StockLevel(STORE, MILK, 5, 2, 3)));

        mockMvc.perform(get("/api/v1/admin/inventory/stock")
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(3));
    }

    @Test
    void stockTheStoreNeverHadIs404() throws Exception {
        when(inventoryService.findStockLevel(STORE, MILK)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/admin/inventory/stock")
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STOCK_NOT_FOUND"));
    }

    @Test
    void aStockLookupNeedsBothIds() throws Exception {
        mockMvc.perform(get("/api/v1/admin/inventory/stock").param("storeId", STORE.value().toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/inventory/stock")
                        .param("storeId", "not-a-uuid")
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(inventoryService);
    }

    private ResultActions receive(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/inventory/receipts")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions writeOff(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/inventory/write-offs")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String stockBody(int quantity) {
        return """
                {"storeId": "%s", "productId": "%s", "quantity": %d}"""
                .formatted(STORE.value(), MILK.value(), quantity);
    }

    private static String writeOffBody(int quantity, String reason) {
        return """
                {"storeId": "%s", "productId": "%s", "quantity": %d, "reason": "%s"}"""
                .formatted(STORE.value(), MILK.value(), quantity, reason);
    }
}