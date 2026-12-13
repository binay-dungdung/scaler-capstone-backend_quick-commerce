package com.binaydungdung.quickcommerce.payment.dtos;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record RefundResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) UUID paymentId,
        @Schema(requiredMode = REQUIRED) UUID orderId,
        @Schema(requiredMode = REQUIRED) MoneyResponse amount,
        @Schema(requiredMode = REQUIRED) RefundReason reason,
        @Schema(requiredMode = REQUIRED) RefundStatus status,
        @Schema(requiredMode = REQUIRED) GatewayName gateway,
        @Schema(description = "Set once the gateway took the refund", example = "rfnd_FP8QHiV938haTz")
        String gatewayRefundId,
        @Schema(requiredMode = REQUIRED, example = "1", description = "Goes up each time a failed refund is sent again")
        int round,
        @Schema(requiredMode = REQUIRED, example = "1", description = "Calls made to the gateway about it")
        int attempts,
        @Schema(description = "Why the latest call to the gateway got no answer, or how the round before failed")
        String lastError,
        @Schema(description = "The gateway's reason for the failure", example = "insufficient_funds")
        String failureReason,
        @Schema(requiredMode = REQUIRED) Instant createdAt,
        Instant refundedAt,
        Instant failedAt
) {

    public static RefundResponse of(RefundDetails refund) {
        if (refund == null) {
            return null;
        }
        return new RefundResponse(refund.id().value(), refund.paymentId().value(), refund.orderId(),
                MoneyResponse.of(refund.amount()), refund.reason(), refund.status(), refund.gateway(),
                refund.gatewayRefundId(), refund.round(), refund.attempts(), refund.lastError(),
                refund.failureReason(), refund.createdAt(), refund.refundedAt(), refund.failedAt());
    }
}
