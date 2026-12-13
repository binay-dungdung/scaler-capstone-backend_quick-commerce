package com.binaydungdung.quickcommerce.payment.dtos;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record PaymentResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) UUID orderId,
        @Schema(requiredMode = REQUIRED) UUID accountId,
        @Schema(requiredMode = REQUIRED) MoneyResponse amount,
        @Schema(requiredMode = REQUIRED) PaymentStatus status,
        @Schema(description = "The gateway that holds the gateway order; null only while no gateway could be reached")
        GatewayName gateway,
        @Schema(description = "Null only while no gateway could be reached") String gatewayOrderId,
        @Schema(description = "Set once the gateway captured the money") String gatewayPaymentId,
        @Schema(requiredMode = REQUIRED, example = "0") int failedAttempts,
        @Schema(example = "Card declined by the bank") String lastFailureReason,
        @Schema(requiredMode = REQUIRED) Instant createdAt,
        @Schema(requiredMode = REQUIRED) Instant expiresAt,
        Instant paidAt,
        @Schema(requiredMode = REQUIRED, description = "The money was captured after the payment ended and has to go "
                + "back") boolean paidAfterEnd,
        @Schema(description = "The refund of the payment; null while it has none") RefundResponse refund
) {

    public static PaymentResponse of(PaymentDetails payment) {
        return new PaymentResponse(payment.id().value(), payment.orderId(), payment.accountId().value(),
                MoneyResponse.of(payment.amount()), payment.status(), payment.gateway(), payment.gatewayOrderId(),
                payment.gatewayPaymentId(), payment.failedAttempts(), payment.lastFailureReason(),
                payment.createdAt(), payment.expiresAt(), payment.paidAt(), payment.paidAfterEnd(),
                RefundResponse.of(payment.refund()));
    }
}