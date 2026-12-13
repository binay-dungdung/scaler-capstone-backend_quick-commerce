package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

public sealed interface AddProductFailure {

    /** No active category has the id. */
    record UnknownCategory(CategoryId categoryId) implements AddProductFailure {
    }

    /** The selling price is higher than the MRP printed on the pack, which Indian law does not allow. */
    record PriceAboveMrp(Money price, Money mrp) implements AddProductFailure {
    }
}