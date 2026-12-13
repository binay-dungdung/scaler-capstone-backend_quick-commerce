package com.binaydungdung.quickcommerce.inventory.controllers;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.MovementKind;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.StockLevel;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementDetails;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementPage;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffFailure;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffStockCommand;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Request mapping, validation and the JSON shape. The roles are checked by the server's security rules; the caller here
 * is a store operator, named by their account id as the access token would name them, who runs the store unless a test
 * says otherwise.
 */
@WebMvcTest(AdminInventoryController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminInventoryControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final Principal CALLER = BINAY.value()::toString;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private InventoryService inventoryService;
    @MockitoBean
    private StoreOperatorService storeOperators;

    @BeforeEach
    void theCallerRunsTheStore() {
        when(storeOperators.runsStore(new StoreStaff(BINAY, false), STORE)).thenReturn(true);
    }

    @Test
    void receiveStockShouldReturnNewCounts() throws Exception {
        when(inventoryService.receiveStock(any())).thenReturn(Result.success(new StockLevel(STORE, MILK, 30, 4, 26)));

        receive(stockBody(24))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.onHand").value(30))
                .andExpect(jsonPath("$.reserved").value(4))
                .andExpect(jsonPath("$.available").value(26));

        verify(inventoryService).receiveStock(new ReceiveStockCommand(STORE, MILK, 24, BINAY));
    }

    @Test
    void receiveStockWhenStoreOrProductIsUnknownShouldReturn400WithCode() throws Exception {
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
    void receiveStockWhenRequestIsInvalidShouldReturn400() throws Exception {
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
    void writeOffStockShouldPassReason() throws Exception {
        when(inventoryService.writeOffStock(any())).thenReturn(Result.success(new StockLevel(STORE, MILK, 8, 0, 8)));

        writeOff(writeOffBody(2, "EXPIRED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(8));

        verify(inventoryService).writeOffStock(new WriteOffStockCommand(STORE, MILK, 2, WriteOffReason.EXPIRED,
                BINAY));
    }

    @Test
    void writeOffStockWhenMoreThanAvailableShouldReturn409() throws Exception {
        when(inventoryService.writeOffStock(any())).thenReturn(Result.failure(new WriteOffFailure.NotEnoughStock(1)));

        writeOff(writeOffBody(2, "DAMAGED"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ENOUGH_STOCK"))
                .andExpect(jsonPath("$.detail").value("Only 1 units are available to write off"));
    }

    @Test
    void writeOffStockWhenReasonIsUnknownShouldReturn400() throws Exception {
        writeOff(writeOffBody(2, "STOLEN")).andExpect(status().isBadRequest());
        writeOff(stockBody(2)).andExpect(status().isBadRequest());

        verifyNoInteractions(inventoryService);
    }

    @Test
    void getStockShouldReturnStoresStockOfProduct() throws Exception {
        when(inventoryService.findStockLevel(STORE, MILK))
                .thenReturn(Optional.of(new StockLevel(STORE, MILK, 5, 2, 3)));

        mockMvc.perform(get("/api/v1/admin/inventory/stock").principal(CALLER)
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(3));
    }

    @Test
    void getStockWhenStoreNeverHadProductShouldReturn404() throws Exception {
        when(inventoryService.findStockLevel(STORE, MILK)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/admin/inventory/stock").principal(CALLER)
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STOCK_NOT_FOUND"));
    }

    @Test
    void getStockWhenIdIsMissingShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/inventory/stock").principal(CALLER)
                        .param("storeId", STORE.value().toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/inventory/stock").principal(CALLER)
                        .param("storeId", "not-a-uuid")
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(inventoryService);
    }

    @Test
    void inventoryEndpointsWhenCallerDoesNotRunStoreShouldReturn403BeforeService() throws Exception {
        when(storeOperators.runsStore(new StoreStaff(BINAY, false), STORE)).thenReturn(false);

        receive(stockBody(24))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        writeOff(writeOffBody(2, "EXPIRED")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/inventory/stock").principal(CALLER)
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(get("/api/v1/admin/inventory/movements").principal(CALLER)
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));

        verifyNoInteractions(inventoryService);
    }

    @Test
    void listMovementsShouldShowWhoRecordedReceiptsAndWriteOffs() throws Exception {
        Instant at = Instant.parse("2026-12-02T04:30:00Z");
        UUID received = UUID.fromString("3e6a1c2b-9d4f-4a87-b1e0-6f2c5d8a9b10");
        UUID reserved = UUID.fromString("7b1d4e9a-2c6f-4d3b-a8e5-0c9f1b2d3e44");
        ReservationId reservation = new ReservationId(UUID.fromString("5d2e8f1a-3b7c-4e9d-8a6b-1c0f2e3d4a55"));
        when(inventoryService.listMovements(STORE, MILK, new Paging(1, 2))).thenReturn(new StockMovementPage(List.of(
                new StockMovementDetails(reserved, MovementKind.RESERVED, 3, null, reservation, null,
                        at.plusSeconds(60)),
                new StockMovementDetails(received, MovementKind.RECEIVED, 24, null, null, BINAY, at)), 1, 2, true));

        mockMvc.perform(get("/api/v1/admin/inventory/movements").principal(CALLER)
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString())
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movements[0].id").value(reserved.toString()))
                .andExpect(jsonPath("$.movements[0].kind").value("RESERVED"))
                .andExpect(jsonPath("$.movements[0].reservationId").value(reservation.value().toString()))
                .andExpect(jsonPath("$.movements[0].recordedBy").doesNotExist())
                .andExpect(jsonPath("$.movements[1].kind").value("RECEIVED"))
                .andExpect(jsonPath("$.movements[1].quantity").value(24))
                .andExpect(jsonPath("$.movements[1].recordedBy").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.movements[1].recordedAt").value("2026-12-02T04:30:00Z"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.hasMore").value(true));
    }

    @Test
    void listMovementsWhenIdMissingOrPageOutOfRangeShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/inventory/movements").principal(CALLER)
                        .param("storeId", STORE.value().toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/inventory/movements").principal(CALLER)
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString())
                        .param("size", "51"))
                .andExpect(status().isBadRequest());

        verify(inventoryService, never()).listMovements(any(), any(), any());
    }

    @Test
    void getStockWhenPlatformAdminShouldPassAdminToStoreCheck() throws Exception {
        when(storeOperators.runsStore(new StoreStaff(BINAY, true), STORE)).thenReturn(true);
        when(inventoryService.findStockLevel(STORE, MILK))
                .thenReturn(Optional.of(new StockLevel(STORE, MILK, 5, 2, 3)));

        mockMvc.perform(get("/api/v1/admin/inventory/stock").principal(CALLER)
                        .with(request -> {
                            request.addUserRole("PLATFORM_ADMIN");
                            return request;
                        })
                        .param("storeId", STORE.value().toString())
                        .param("productId", MILK.value().toString()))
                .andExpect(status().isOk());

        verify(storeOperators).runsStore(new StoreStaff(BINAY, true), STORE);
    }

    private ResultActions receive(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/inventory/receipts").principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions writeOff(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/inventory/write-offs").principal(CALLER)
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