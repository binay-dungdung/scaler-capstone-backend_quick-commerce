package com.binaydungdung.quickcommerce.messaging.services;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.observation.transport.SenderContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OutboxTracing against a registry whose handlers stand in for a tracing library: one writes a traceparent into
 * whatever is being sent, the other notes the traceparent of whatever is being received. The server test of the
 * event flow checks the same thing with the real tracer.
 */
class OutboxTracingTest {

    private static final String TRACE_PARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private final List<String> received = new ArrayList<>();

    @Test
    void currentTraceParentWhenTracingIsOffShouldReturnNull() {
        assertThat(new OutboxTracing(ObservationRegistry.NOOP).currentTraceParent()).isNull();
    }

    @Test
    void currentTraceParentShouldReturnWhatTracingWritesForSending() {
        OutboxTracing tracing = new OutboxTracing(registry(TRACE_PARENT));

        assertThat(tracing.currentTraceParent()).isEqualTo(TRACE_PARENT);
    }

    @Test
    void currentTraceParentWhenTracingWritesSomethingElseShouldReturnNull() {
        OutboxTracing tracing = new OutboxTracing(registry("b3-not-a-traceparent"));

        assertThat(tracing.currentTraceParent()).isNull();
    }

    @Test
    void inTraceShouldRunSendInReceivedTrace() {
        OutboxTracing tracing = new OutboxTracing(registry(TRACE_PARENT));

        String result = tracing.inTrace(TRACE_PARENT, () -> "sent");

        assertThat(result).isEqualTo("sent");
        assertThat(received).containsExactly(TRACE_PARENT);
    }

    @Test
    void inTraceWhenEventHasNoTraceParentShouldRunSendOutsideAnyTrace() {
        OutboxTracing tracing = new OutboxTracing(registry(TRACE_PARENT));

        String result = tracing.inTrace(null, () -> "sent");

        assertThat(result).isEqualTo("sent");
        assertThat(received).isEmpty();
    }

    private ObservationRegistry registry(String traceParentToWrite) {
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new ObservationHandler<SenderContext<Object>>() {
            @Override
            public void onStart(SenderContext<Object> context) {
                context.getSetter().set(context.getCarrier(), "traceparent", traceParentToWrite);
            }

            @Override
            public boolean supportsContext(Observation.Context context) {
                return context instanceof SenderContext;
            }
        });
        registry.observationConfig().observationHandler(new ObservationHandler<ReceiverContext<Object>>() {
            @Override
            public void onStart(ReceiverContext<Object> context) {
                received.add(context.getGetter().get(context.getCarrier(), "traceparent"));
            }

            @Override
            public boolean supportsContext(Observation.Context context) {
                return context instanceof ReceiverContext;
            }
        });
        return registry;
    }
}
