package com.binaydungdung.quickcommerce.payment.web;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the server's tests check that only platform admins get in. */
@WebMvcTest(AdminPaymentController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminPaymentControllerTest {

    private static final UUID ORDER = UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a");
    private static final PaymentDetails PAYMENT = new PaymentDetails(
            new PaymentId(UUID.fromString("5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c")), ORDER,
            new AccountId(UUID.fromString("0f0e5a7c-3b1d-4c55-9d1e-2a6b8c4d7e01")), rupees("149.50"),
            PaymentStatus.EXPIRED, GatewayName.RAZORPAY, "order_1", "pay_1", 2, "Card declined by the bank", NOW,
            NOW.plus(Duration.ofMinutes(10)), NOW.plus(Duration.ofMinutes(11)));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private PaymentService paymentService;

    @Test
    void anOrdersPaymentIsShownWithItsGatewayAndWhetherItsMoneyHasToGoBack() throws Exception {
        when(paymentService.findByOrderId(ORDER)).thenReturn(Optional.of(PAYMENT));

        mockMvc.perform(get(AdminPaymentController.PATH).param("orderId", ORDER.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.orderId").value(ORDER.toString()))
                .andExpect(jsonPath("$.amount.amount").value(149.50))
                .andExpect(jsonPath("$.amount.currency").value("INR"))
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.gateway").value("RAZORPAY"))
                .andExpect(jsonPath("$.gatewayOrderId").value("order_1"))
                .andExpect(jsonPath("$.failedAttempts").value(2))
                .andExpect(jsonPath("$.lastFailureReason").value("Card declined by the bank"))
                .andExpect(jsonPath("$.paidAfterEnd").value(true));
    }

    @Test
    void anOrderWithoutAPaymentAnswers404AndAMissingOrderIdAnswers400() throws Exception {
        when(paymentService.findByOrderId(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(AdminPaymentController.PATH).param("orderId", ORDER.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
        mockMvc.perform(get(AdminPaymentController.PATH))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(AdminPaymentController.PATH).param("orderId", "not-a-uuid"))
                .andExpect(status().isBadRequest());
    }
}