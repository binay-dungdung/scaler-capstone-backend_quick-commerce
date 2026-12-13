package com.binaydungdung.quickcommerce.ordering.controllers;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutService;
import com.binaydungdung.quickcommerce.ordering.api.StartCheckoutCommand;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the caller is the principal set on each request, as the access token would set it. */
@WebMvcTest(CheckoutController.class)
@AutoConfigureMockMvc(addFilters = false)
class CheckoutControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f0e5a7c-3b1d-4c55-9d1e-2a6b8c4d7e01"));
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-05T04:40:00Z");

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private CheckoutService checkoutService;

    @Test
    void startCheckoutShouldCreateCheckoutOfCallersCartAndNeverCache() throws Exception {
        CheckoutId id = new CheckoutId(UUID.randomUUID());
        when(checkoutService.startCheckout(any())).thenReturn(Result.success(new CheckoutDetails(id, STORE,
                List.of(new CheckoutItemDetails(MILK, "Toned Milk", "500 ml", 2, rupees("29"), rupees("58"), true)),
                rupees("58"), true, HOME, EXPIRES_AT, Duration.ofMinutes(14))));

        mockMvc.perform(checkout())
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.id").value(id.value().toString()))
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.items[0].productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.items[0].price.amount").value(29.00))
                .andExpect(jsonPath("$.items[0].lineTotal.amount").value(58.00))
                .andExpect(jsonPath("$.items[0].priceChanged").value(true))
                .andExpect(jsonPath("$.total.amount").value(58.00))
                .andExpect(jsonPath("$.pricesChanged").value(true))
                .andExpect(jsonPath("$.deliveryAddress.address").value(HOME.text()))
                .andExpect(jsonPath("$.deliveryAddress.latitude").value(12.9716))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-05T04:40:00Z"))
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").value(14));
        verify(checkoutService).startCheckout(new StartCheckoutCommand(BINAY, HOME));
    }

    @Test
    void startCheckoutWhenRefusedShouldTellClientWhatToFix() throws Exception {
        StoreId otherStore = new StoreId(UUID.randomUUID());
        when(checkoutService.startCheckout(any()))
                .thenReturn(Result.failure(new CheckoutFailure.NotServiceable()))
                .thenReturn(Result.failure(new CheckoutFailure.StoreClosed(EXPIRES_AT)))
                .thenReturn(Result.failure(new CheckoutFailure.CartEmpty()))
                .thenReturn(Result.failure(new CheckoutFailure.CartForAnotherStore(otherStore, STORE)))
                .thenReturn(Result.failure(new CheckoutFailure.NoLongerSold(List.of(MILK))))
                .thenReturn(Result.failure(new CheckoutFailure.AboveMaxPerOrder(
                        List.of(new CheckoutFailure.ProductLimit(MILK, 6, 5)))))
                .thenReturn(Result.failure(new CheckoutFailure.OutOfStock(
                        List.of(new CheckoutFailure.Shortage(MILK, 2, 1)))))
                .thenReturn(Result.failure(new CheckoutFailure.StoreBusy(STORE)))
                .thenReturn(Result.failure(new CheckoutFailure.CheckoutInProgress()));

        mockMvc.perform(checkout()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOT_SERVICEABLE"));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STORE_CLOSED"))
                .andExpect(jsonPath("$.opensAt").value("2026-12-05T04:40:00Z"));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_EMPTY"));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_FOR_ANOTHER_STORE"))
                .andExpect(jsonPath("$.cartStoreId").value(otherStore.value().toString()))
                .andExpect(jsonPath("$.servingStoreId").value(STORE.value().toString()));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_LONGER_SOLD"))
                .andExpect(jsonPath("$.productIds[0]").value(MILK.value().toString()));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ABOVE_MAX_PER_ORDER"))
                .andExpect(jsonPath("$.products[0].productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.products[0].quantity").value(6))
                .andExpect(jsonPath("$.products[0].maxPerOrder").value(5));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.shortages[0].productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.shortages[0].requested").value(2))
                .andExpect(jsonPath("$.shortages[0].available").value(1));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(jsonPath("$.code").value("STORE_BUSY"));
        mockMvc.perform(checkout()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHECKOUT_IN_PROGRESS"));
    }

    private static MockHttpServletRequestBuilder checkout() {
        return post("/api/v1/checkouts").principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"address": "%s", "latitude": 12.9716, "longitude": 77.6412}""".formatted(HOME.text()));
    }
}