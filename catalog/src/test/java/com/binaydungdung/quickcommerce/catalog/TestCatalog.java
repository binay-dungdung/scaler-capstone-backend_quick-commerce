package com.binaydungdung.quickcommerce.catalog;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.math.BigDecimal;
import java.time.Instant;

/** Values shared by the catalog tests. */
public final class TestCatalog {

    public static final Instant NOW = Instant.parse("2026-12-02T04:30:00Z");

    private TestCatalog() {
    }

    public static Money rupees(String amount) {
        return Money.inr(new BigDecimal(amount));
    }
}