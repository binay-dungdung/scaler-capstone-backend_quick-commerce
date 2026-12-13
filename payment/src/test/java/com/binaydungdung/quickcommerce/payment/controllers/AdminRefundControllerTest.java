package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundPage;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundService;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.payment.api.RetryRefundFailure;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the server's tests check that only platform admins get in. */
@WebMvcTest(AdminRefundController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminRefundControllerTest {

    private static final RefundId REFUND_ID = new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e"));
    private static final RefundDetails FAILED = new RefundDetails(REFUND_ID,
            new PaymentId(UUID.fromString("5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c")),
            UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"), rupees("149.50"), RefundReason.ORDER_CANCELLED,
            RefundStatus.FAILED, GatewayName.STRIPE, "re_1", 1, 3, "read timed out", "insufficient_funds", NOW, null,
            NOW.plus(Duration.ofDays(1)));
    private static final RefundDetails RETRIED = new RefundDetails(REFUND_ID, FAILED.paymentId(), FAILED.orderId(),
            FAILED.amount(), FAILED.reason(), RefundStatus.PENDING, GatewayName.STRIPE, null, 2, 3,
            "Round 1 (re_1) failed: insufficient_funds", null, NOW, null, null);

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private RefundService refundService;

    @Test
    void listFailedShouldReturnOnePageAtATime() throws Exception {
        when(refundService.listFailed(0, 20)).thenReturn(new RefundPage(List.of(FAILED), 0, 20, false));
        when(refundService.listFailed(2, 5)).thenReturn(new RefundPage(List.of(), 2, 5, false));

        mockMvc.perform(get(AdminRefundController.PATH))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.refunds[0].id").value(REFUND_ID.value().toString()))
                .andExpect(jsonPath("$.refunds[0].status").value("FAILED"))
                .andExpect(jsonPath("$.refunds[0].gateway").value("STRIPE"))
                .andExpect(jsonPath("$.refunds[0].failureReason").value("insufficient_funds"))
                .andExpect(jsonPath("$.refunds[0].attempts").value(3))
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(get(AdminRefundController.PATH).param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2));
        mockMvc.perform(get(AdminRefundController.PATH).param("size", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getRefundShouldReturnRefundAndWhenUnknownShouldReturn404() throws Exception {
        when(refundService.findRefund(any())).thenAnswer(call ->
                REFUND_ID.equals(call.getArgument(0)) ? Optional.of(FAILED) : Optional.empty());

        mockMvc.perform(get(AdminRefundController.PATH + "/{refundId}", REFUND_ID.value()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(FAILED.orderId().toString()))
                .andExpect(jsonPath("$.amount.amount").value(149.50));
        mockMvc.perform(get(AdminRefundController.PATH + "/{refundId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_FOUND"));
    }

    @Test
    void retryRefundShouldSendFailedRefundAndWhenNotFailedShouldReturn409() throws Exception {
        RefundId other = new RefundId(UUID.randomUUID());
        RefundId unknown = new RefundId(UUID.randomUUID());
        when(refundService.retryRefund(REFUND_ID)).thenReturn(Result.success(RETRIED));
        when(refundService.retryRefund(other))
                .thenReturn(Result.failure(new RetryRefundFailure.NotFailed(other, RefundStatus.PROCESSING)));
        when(refundService.retryRefund(unknown))
                .thenReturn(Result.failure(new RetryRefundFailure.RefundNotFound(unknown)));

        mockMvc.perform(post(AdminRefundController.PATH + "/{refundId}/retry", REFUND_ID.value()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.round").value(2))
                .andExpect(jsonPath("$.lastError").value("Round 1 (re_1) failed: insufficient_funds"));
        mockMvc.perform(post(AdminRefundController.PATH + "/{refundId}/retry", other.value()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_FAILED"));
        mockMvc.perform(post(AdminRefundController.PATH + "/{refundId}/retry", unknown.value()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_FOUND"));
        mockMvc.perform(post(AdminRefundController.PATH + "/{refundId}/retry", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        verify(refundService, never()).listFailed(any(Integer.class), any(Integer.class));
    }
}
