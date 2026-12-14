package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape. The caller is a store operator who runs the store unless a test says not. */
@WebMvcTest(AdminDeliveryController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminDeliveryControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final AccountId OPERATOR = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final Principal CALLER = OPERATOR.value()::toString;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private DeliveryService deliveryService;
    @MockitoBean
    private StoreOperatorService storeOperators;

    @Test
    void listDeliveriesShouldReturnStoresUnfinishedDeliveries() throws Exception {
        when(storeOperators.runsStore(new StoreStaff(OPERATOR, false), STORE)).thenReturn(true);
        OrderId order = new OrderId(UUID.fromString("2b9d4c61-7e0a-4f3b-9c1d-8e5f6a7b0c12"));
        when(deliveryService.listActiveDeliveries(STORE)).thenReturn(List.of(new DeliveryDetails(order, STORE,
                DeliveryStatus.WAITING_FOR_RIDER, null, Instant.parse("2026-12-09T04:30:00Z"), null, null, null, 0)));

        mockMvc.perform(get("/api/v1/admin/deliveries").principal(CALLER).param("storeId", STORE.value().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderId").value(order.value().toString()))
                .andExpect(jsonPath("$[0].status").value("WAITING_FOR_RIDER"))
                .andExpect(jsonPath("$[0].riderId").doesNotExist())
                .andExpect(jsonPath("$[0].packedAt").value("2026-12-09T04:30:00Z"))
                .andExpect(jsonPath("$[0].version").value(0));
    }

    @Test
    void listDeliveriesWhenOtherStoreOrNoStoreShouldRefuse() throws Exception {
        mockMvc.perform(get("/api/v1/admin/deliveries").principal(CALLER).param("storeId", STORE.value().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(get("/api/v1/admin/deliveries").principal(CALLER))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(deliveryService);
    }
}
