package com.binaydungdung.quickcommerce.shared.logging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LogContextTaskDecoratorTest {

    private final LogContextTaskDecorator decorator = new LogContextTaskDecorator();
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    @AfterEach
    void tearDown() {
        MDC.clear();
        pool.shutdownNow();
    }

    @Test
    void decorateShouldRunTaskWithSubmittersLogContext() throws Exception {
        Map<String, String> seen = new HashMap<>();
        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        MDC.put("user.id", "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");

        pool.submit(decorator.decorate(() -> seen.putAll(MDC.getCopyOfContextMap()))).get(5, TimeUnit.SECONDS);

        assertThat(seen).containsEntry("traceId", "4bf92f3577b34da6a3ce929d0e0e4736")
                .containsEntry("user.id", "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");
    }

    @Test
    void decorateShouldPutPoolThreadsOwnContextBackAfterTask() throws Exception {
        pool.submit(() -> MDC.put("pool", "own")).get(5, TimeUnit.SECONDS);
        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");

        pool.submit(decorator.decorate(() -> { })).get(5, TimeUnit.SECONDS);

        Map<String, String> after = pool.submit(MDC::getCopyOfContextMap).get(5, TimeUnit.SECONDS);
        assertThat(after).containsExactly(Map.entry("pool", "own"));
    }

    @Test
    void decorateWhenSubmitterHasNoContextShouldRunTaskWithEmptyContext() throws Exception {
        pool.submit(() -> MDC.put("pool", "own")).get(5, TimeUnit.SECONDS);
        Map<String, String> seen = new HashMap<>();

        pool.submit(decorator.decorate(() -> {
            Map<String, String> context = MDC.getCopyOfContextMap();
            if (context != null) {
                seen.putAll(context);
            }
        })).get(5, TimeUnit.SECONDS);

        assertThat(seen).isEmpty();
    }
}
