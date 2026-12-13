package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * Gateways send amounts as whole numbers of the currency's smallest unit, such as paise for rupees: Rs 149.50 is
 * 14950. Money already has exactly the currency's number of decimal places, so nothing is rounded either way.
 */
public final class MinorUnits {

    private MinorUnits() {
    }

    public static long of(Money money) {
        return money.amount().movePointRight(money.currency().getDefaultFractionDigits()).longValueExact();
    }

    /** Throws IllegalArgumentException for a negative amount or a currency code Java does not know. */
    public static Money toMoney(long minorUnits, String currencyCode) {
        Currency currency = Currency.getInstance(currencyCode);
        return new Money(BigDecimal.valueOf(minorUnits, currency.getDefaultFractionDigits()), currency);
    }
}