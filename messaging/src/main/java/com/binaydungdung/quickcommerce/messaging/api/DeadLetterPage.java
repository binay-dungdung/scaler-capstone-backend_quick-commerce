package com.binaydungdung.quickcommerce.messaging.api;

import java.util.List;

public record DeadLetterPage(List<DeadLetterDetails> deadLetters, int page, int size, boolean hasMore) {

    public DeadLetterPage {
        deadLetters = List.copyOf(deadLetters);
    }
}
