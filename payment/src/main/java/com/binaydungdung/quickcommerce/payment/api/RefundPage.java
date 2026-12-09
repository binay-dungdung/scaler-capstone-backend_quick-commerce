package com.binaydungdung.quickcommerce.payment.api;

import java.util.List;

/** One page of refunds. {@code hasMore} says whether the next page has any. */
public record RefundPage(List<RefundDetails> refunds, int page, int size, boolean hasMore) {

    public RefundPage {
        refunds = List.copyOf(refunds);
    }
}
