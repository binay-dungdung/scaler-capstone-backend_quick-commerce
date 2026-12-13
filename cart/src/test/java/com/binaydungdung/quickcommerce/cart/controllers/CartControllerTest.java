package com.binaydungdung.quickcommerce.cart.controllers;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartFailure;
import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.cart.api.SetItemQuantityCommand;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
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
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.cart.TestCart.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the caller is the principal set on each request, as the access token would set it. */
@WebMvcTest(CartController.class)
@AutoConfigureMockMvc(addFilters = false)
class CartControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f0e5a7c-3b1d-4c55-9d1e-2a6b8c4d7e01"));
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final ProductId EGGS = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a02"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final CartDetails CART = new CartDetails(STORE, List.of(
            new CartItemDetails(MILK, "Toned Milk", "500 ml", 2, 5, rupees("29"), rupees("27"), rupees("58"),
                    ItemAvailability.FEW_LEFT),
            new CartItemDetails(EGGS, "Eggs", "6 pcs", 1, null, null, rupees("60"), null,
                    ItemAvailability.NO_LONGER_SOLD)),
            rupees("58"), true, true);

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private CartService cartService;

    @Test
    void getCartShouldReturnCallersCartAndNeverCache() throws Exception {
        when(cartService.getCart(BINAY)).thenReturn(CART);

        mockMvc.perform(get("/api/v1/cart").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.total.amount").value(58.00))
                .andExpect(jsonPath("$.total.currency").value("INR"))
                .andExpect(jsonPath("$.pricesChanged").value(true))
                .andExpect(jsonPath("$.hasUnavailableItems").value(true))
                .andExpect(jsonPath("$.items[0].productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].maxPerOrder").value(5))
                .andExpect(jsonPath("$.items[0].price.amount").value(29.00))
                .andExpect(jsonPath("$.items[0].priceWhenAdded.amount").value(27.00))
                .andExpect(jsonPath("$.items[0].lineTotal.amount").value(58.00))
                .andExpect(jsonPath("$.items[0].availability").value("FEW_LEFT"))
                .andExpect(jsonPath("$.items[1].availability").value("NO_LONGER_SOLD"))
                .andExpect(jsonPath("$.items[1].price").isEmpty())
                .andExpect(jsonPath("$.items[1].lineTotal").isEmpty());
    }

    @Test
    void getCartWhenNoCartShouldReturnEmptyCartWithNoStore() throws Exception {
        when(cartService.getCart(BINAY)).thenReturn(CartDetails.none());

        mockMvc.perform(get("/api/v1/cart").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").isEmpty())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total.amount").value(0.00));
    }

    @Test
    void setItemQuantityShouldActOnCallersCart() throws Exception {
        SetItemQuantityCommand command = new SetItemQuantityCommand(BINAY, STORE, MILK, 2);
        when(cartService.setItemQuantity(command)).thenReturn(Result.success(CART));

        mockMvc.perform(setQuantity(MILK.value().toString(), STORE.value().toString(), "2"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));

        verify(cartService).setItemQuantity(command);
    }

    @Test
    void setItemQuantityWhenServiceFailsShouldReturnEachFailuresCode() throws Exception {
        expectProblem(new CartFailure.UnknownStore(STORE), 400, "UNKNOWN_STORE");
        expectProblem(new CartFailure.UnknownProduct(MILK), 400, "UNKNOWN_PRODUCT");
        expectProblem(new CartFailure.AboveMaxPerOrder(MILK, 5), 400, "ABOVE_MAX_PER_ORDER");
        expectProblem(new CartFailure.CartFull(50), 409, "CART_FULL");
    }

    @Test
    void setItemQuantityWhenRequestIsInvalidShouldReturn400BeforeService() throws Exception {
        mockMvc.perform(setQuantity(MILK.value().toString(), STORE.value().toString(), "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(setQuantity(MILK.value().toString(), STORE.value().toString(), "51"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(setQuantity(MILK.value().toString(), STORE.value().toString(), "null"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(setQuantity(MILK.value().toString(), "not-a-uuid", "1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(setQuantity("milk", STORE.value().toString(), "1"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(cartService);
    }

    @Test
    void removeItemShouldReturnCart() throws Exception {
        when(cartService.removeItem(BINAY, EGGS)).thenReturn(CART);

        mockMvc.perform(delete("/api/v1/cart/items/{productId}", EGGS.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(MILK.value().toString()));
    }

    @Test
    void emptyCartShouldReturn204() throws Exception {
        mockMvc.perform(delete("/api/v1/cart").principal(CALLER))
                .andExpect(status().isNoContent());

        verify(cartService).emptyCart(BINAY);
    }

    private void expectProblem(CartFailure failure, int status, String code) throws Exception {
        when(cartService.setItemQuantity(any())).thenReturn(Result.failure(failure));

        mockMvc.perform(setQuantity(MILK.value().toString(), STORE.value().toString(), "1"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static MockHttpServletRequestBuilder setQuantity(String productId, String storeId, String quantity) {
        return put("/api/v1/cart/items/{productId}", productId)
                .principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId": "%s", "quantity": %s}""".formatted(storeId, quantity));
    }
}