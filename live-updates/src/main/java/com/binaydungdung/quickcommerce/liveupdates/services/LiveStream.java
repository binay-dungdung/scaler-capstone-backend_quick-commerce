package com.binaydungdung.quickcommerce.liveupdates.services;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One open stream: the client's connection, its view and the updates waiting to be written. Kafka's consumer thread
 * only puts updates in the queue; one of the sender threads writes them, one stream at a time, so a client that reads
 * slowly holds up only its own stream. Only a sender thread touches the emitter. Nothing is written until the snapshot
 * is in the queue, and the snapshot goes first, so updates that arrived while it was read come after it, and the view
 * drops the ones it already had.
 */
public final class LiveStream {

    private static final Object HEARTBEAT = new Object();

    private final StreamKind kind;
    private final UUID accountId;
    private final Set<String> keys;
    private final SseEmitter emitter;
    private final StreamView view;
    private final Instant closeAt;
    private final CloseReason closeAtReason;
    private final long reconnectMillis;
    private final int queueSize;
    private final Executor sender;
    private final LiveStreams owner;
    private final Deque<Object> queue = new ArrayDeque<>();
    private boolean started;
    private boolean draining;
    private boolean closing;
    private volatile long lastSentNanos = System.nanoTime();
    private final AtomicBoolean removed = new AtomicBoolean();

    LiveStream(StreamKind kind, UUID accountId, Set<String> keys, SseEmitter emitter, StreamView view, Instant closeAt,
               CloseReason closeAtReason, long reconnectMillis, int queueSize, Executor sender, LiveStreams owner) {
        this.kind = kind;
        this.accountId = accountId;
        this.keys = Set.copyOf(keys);
        this.emitter = emitter;
        this.view = view;
        this.closeAt = closeAt;
        this.closeAtReason = closeAtReason;
        this.reconnectMillis = reconnectMillis;
        this.queueSize = queueSize;
        this.sender = sender;
        this.owner = owner;
    }

    public SseEmitter emitter() {
        return emitter;
    }

    StreamKind kind() {
        return kind;
    }

    UUID accountId() {
        return accountId;
    }

    Set<String> keys() {
        return keys;
    }

    Instant closeAt() {
        return closeAt;
    }

    /** True the first time only, so the stream is counted out once. */
    boolean markRemoved() {
        return removed.compareAndSet(false, true);
    }

    /**
     * Puts the snapshot first and starts writing. The first message tells the client how long to wait before it
     * reconnects.
     */
    public synchronized void start(List<?> snapshot) {
        if (started || closing) {
            return;
        }
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            queue.addFirst(snapshot.get(i));
        }
        queue.addFirst(Retry.INSTANCE);
        started = true;
        scheduleLocked();
    }

    /** Takes the stream out without writing anything, when the request turns out to need another answer. */
    public void discard() {
        synchronized (this) {
            closing = true;
            queue.clear();
        }
        owner.remove(this, null);
    }

    synchronized void offer(Object update) {
        if (closing) {
            return;
        }
        if (queue.size() >= queueSize) {
            closeLocked(CloseReason.TOO_SLOW);
            return;
        }
        queue.addLast(update);
        scheduleLocked();
    }

    synchronized void close(CloseReason reason) {
        if (!closing) {
            closeLocked(reason);
        }
    }

    /** Called every second: ends the stream at its time, and sends a heartbeat when it has been quiet too long. */
    void check(Instant now, long heartbeatNanos) {
        if (!now.isBefore(closeAt)) {
            close(closeAtReason);
        } else if (System.nanoTime() - lastSentNanos >= heartbeatNanos) {
            offer(HEARTBEAT);
        }
    }

    private void closeLocked(CloseReason reason) {
        closing = true;
        queue.clear();
        queue.addLast(new Close(reason));
        started = true;
        scheduleLocked();
    }

    private void scheduleLocked() {
        if (draining || !started) {
            return;
        }
        draining = true;
        try {
            sender.execute(this::drain);
        } catch (RejectedExecutionException e) {
            draining = false;
            queue.clear();
            closing = true;
            owner.remove(this, CloseReason.SERVER_STOPPING);
        }
    }

    private void drain() {
        while (true) {
            Object item;
            synchronized (this) {
                item = queue.pollFirst();
                if (item == null) {
                    draining = false;
                    return;
                }
            }
            try {
                if (item instanceof Close close) {
                    if (close.reason().toldToClient()) {
                        send(new LiveEvent("reconnect", null, Map.of("reason", close.reason().name())));
                    }
                    end(close.reason());
                    return;
                }
                if (item == HEARTBEAT) {
                    emitter.send(SseEmitter.event().comment("heartbeat"));
                    lastSentNanos = System.nanoTime();
                    continue;
                }
                if (item == Retry.INSTANCE) {
                    emitter.send(SseEmitter.event().reconnectTime(reconnectMillis));
                    lastSentNanos = System.nanoTime();
                    continue;
                }
                for (LiveEvent event : view.render(item)) {
                    send(event);
                }
                if (view.finished()) {
                    LiveEvent last = view.lastEvent();
                    if (last != null) {
                        send(last);
                    }
                    end(CloseReason.FINISHED);
                    return;
                }
            } catch (IOException | IllegalStateException e) {
                gone();
                return;
            }
        }
    }

    private void send(LiveEvent event) throws IOException {
        SseEmitter.SseEventBuilder builder = SseEmitter.event().name(event.name());
        if (event.id() != null) {
            builder.id(event.id());
        }
        emitter.send(builder.data(event.data(), MediaType.APPLICATION_JSON));
        lastSentNanos = System.nanoTime();
        owner.sent(this);
    }

    /** Ends the stream on the server's side; the draining flag stays set, so nothing is written after this. */
    private void end(CloseReason reason) {
        synchronized (this) {
            closing = true;
            queue.clear();
        }
        try {
            emitter.complete();
        } catch (IllegalStateException e) {
            // Already completed by the container
        }
        owner.remove(this, reason);
    }

    private void gone() {
        synchronized (this) {
            closing = true;
            queue.clear();
        }
        owner.remove(this, CloseReason.CLIENT_GONE);
    }

    /** Called by the emitter when the container ended the request: the client went away, or the request timed out. */
    void endedByContainer() {
        synchronized (this) {
            closing = true;
            queue.clear();
        }
        owner.remove(this, CloseReason.CLIENT_GONE);
    }

    private enum Retry {
        INSTANCE
    }

    private record Close(CloseReason reason) {
    }
}
