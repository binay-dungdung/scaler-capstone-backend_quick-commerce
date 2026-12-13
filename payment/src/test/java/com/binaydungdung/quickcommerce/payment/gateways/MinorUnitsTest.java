package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Currency;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorUnitsTest {

    @Test
    void ofAndToMoneyWhenRupeesShouldUsePaiseBothWays() {
        assertThat(MinorUnits.of(rupees("149.50"))).isEqualTo(14950);
        assertThat(MinorUnits.of(rupees("1"))).isEqualTo(100);
        assertThat(MinorUnits.toMoney(14950, "INR")).isEqualTo(rupees("149.50"));
        assertThat(MinorUnits.toMoney(7, "INR")).isEqualTo(rupees("0.07"));
    }

    @Test
    void ofWhenCurrencyHasNoDecimalsShouldSendAmountAsIs() {
        Money yen = new Money(new BigDecimal("500"), Currency.getInstance("JPY"));

        assertThat(MinorUnits.of(yen)).isEqualTo(500);
        assertThat(MinorUnits.toMoney(500, "JPY")).isEqualTo(yen);
    }

    @Test
    void toMoneyWhenAmountNegativeOrCurrencyUnknownShouldThrowException() {
        assertThatThrownBy(() -> MinorUnits.toMoney(-1, "INR")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MinorUnits.toMoney(100, "RUPEES")).isInstanceOf(IllegalArgumentException.class);
    }
}