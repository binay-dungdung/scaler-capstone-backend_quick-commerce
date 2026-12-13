package com.binaydungdung.quickcommerce.shared.web;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record MoneyResponse(
        @Schema(requiredMode = REQUIRED, example = "27.00") BigDecimal amount,
        @Schema(requiredMode = REQUIRED, example = "INR") String currency
) {

    public static MoneyResponse of(Money money) {
        return new MoneyResponse(money.amount(), money.currency().getCurrencyCode());
    }

    public static MoneyResponse ofNullable(Money money) {
        return money == null ? null : of(money);
    }
}
