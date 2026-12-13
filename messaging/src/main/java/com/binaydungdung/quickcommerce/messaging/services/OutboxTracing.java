package com.binaydungdung.quickcommerce.messaging.services;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.observation.transport.SenderContext;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Keeps an event in the trace of the request or job that wrote it, across the gap the outbox puts between writing an
 * event and sending it. When the event is written, {@link #currentTraceParent()} notes the W3C traceparent of the
 * current trace, which is stored with the event. When the relay sends it, {@link #inTrace} carries on that trace, so
 * Kafka's own send observation puts it in the message's traceparent header and the consumer's logs show the same
 * trace id as the request that started it all. It works through Micrometer observations, so the messaging module
 * needs no tracing library: without one the registry is a no-op and events have no traceparent.
 */
public class OutboxTracing {

    static final String TRACE_PARENT = "traceparent";
    static final int TRACE_PARENT_LENGTH = 55;

    private final ObservationRegistry observations;

    public OutboxTracing(ObservationRegistry observations) {
        this.observations = observations;
    }

    /** The traceparent of the current trace, or null when there is none, such as when tracing is off. */
    public String currentTraceParent() {
        Map<String, String> carrier = new HashMap<>();
        SenderContext<Map<String, String>> context = new SenderContext<>(Map::put);
        context.setCarrier(carrier);
        context.setRemoteServiceName("outbox");
        Observation.start("messaging.outbox.write", () -> context, observations).stop();
        String traceParent = carrier.get(TRACE_PARENT);
        return traceParent != null && traceParent.length() == TRACE_PARENT_LENGTH ? traceParent : null;
    }

    /** Runs the send in the trace named by traceParent, or as it is when the event has none. */
    public <T> T inTrace(String traceParent, Supplier<T> send) {
        if (traceParent == null) {
            return send.get();
        }
        ReceiverContext<String> context =
                new ReceiverContext<>((carrier, key) -> TRACE_PARENT.equals(key) ? carrier : null);
        context.setCarrier(traceParent);
        context.setRemoteServiceName("outbox");
        return Observation.createNotStarted("messaging.outbox.relay", () -> context, observations).observe(send);
    }
}
