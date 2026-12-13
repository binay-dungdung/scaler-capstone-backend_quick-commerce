package com.binaydungdung.quickcommerce.shared.domain.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    private static final Currency USD = Currency.getInstance("USD");

    @Test
    void createWhenAmountIsNegativeShouldThrowException() {
        assertThatThrownBy(() -> Money.inr(new BigDecimal("-1.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createWhenMorePaiseThanInrAllowsShouldThrowException() {
        assertThatThrownBy(() -> Money.inr(new BigDecimal("10.005")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2 decimal places");
    }

    @Test
    void equalsWhenTrailingZerosDifferShouldReturnTrue() {
        assertThat(Money.inr(new BigDecimal("10"))).isEqualTo(Money.inr(new BigDecimal("10.00")));
    }

    @Test
    void multiplyShouldReturnLineTotal() {
        Money unitPrice = Money.inr(new BigDecimal("25.50"));

        assertThat(unitPrice.multiply(3)).isEqualTo(Money.inr(new BigDecimal("76.50")));
    }

    @Test
    void multiplyWhenQuantityIsNegativeShouldThrowException() {
        assertThatThrownBy(() -> Money.inr(BigDecimal.TEN).multiply(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void addShouldSumAmountsInSameCurrency() {
        Money sum = Money.inr(new BigDecimal("10.00")).add(Money.inr(new BigDecimal("5.50")));

        assertThat(sum).isEqualTo(Money.inr(new BigDecimal("15.50")));
    }

    @Test
    void addWhenCurrenciesDifferShouldThrowException() {
        assertThatThrownBy(() -> Money.inr(BigDecimal.TEN).add(new Money(BigDecimal.ONE, USD)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void zeroShouldReturnZeroInGivenCurrency() {
        Money zero = Money.zero(USD);

        assertThat(zero.amount()).isEqualByComparingTo("0");
        assertThat(zero.currency()).isEqualTo(USD);
    }
}