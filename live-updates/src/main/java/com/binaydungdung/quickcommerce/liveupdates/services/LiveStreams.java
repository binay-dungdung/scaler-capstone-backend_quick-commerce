package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.liveupdates.configs.LiveUpdatesProperties;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The streams open on this server, found by key: an order, a rider or a store. Every server that serves streams reads
 * the order, delivery and rider location events from Kafka in a consumer group of its own, so each sees every event
 * and hands it to the streams it holds; a load balancer can send a client to any of them.
 *
 * <p>The server takes streams only while its consumer has its partitions: a stream opened before that would miss
 * updates. If the consumer loses its partitions and gets them back, events in between may be lost, so every stream is
 * told to reconnect and gets a fresh snapshot.
 *
 * <p>A stream ends when the caller's access token expires, or at live-updates.max-stream-duration, less a random part
 * of up to a tenth, so streams opened together do not all end together. It stops first when the server shuts down,
 * before the web server waits for open requests, so streams do not hold up a deploy.
 *
 * <p>Metrics: live.streams.open (gauge, by stream), live.streams.opened, live.streams.refused (by reason),
 * live.streams.closed (by stream and reason) and live.events.sent (by stream).
 */
public class LiveStreams implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(LiveStreams.class);
    private static final Duration CHECK_INTERVAL = Duration.ofSeconds(1);
    private static final Duration STOP_WAIT = Duration.ofSeconds(2);

    private final LiveUpdatesProperties properties;
    private final Clock clock;
    private final MeterRegistry meters;
    private final Map<String, Set<LiveStream>> byKey = new ConcurrentHashMap<>();
    private final Set<LiveStream> all = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Integer> perAccount = new ConcurrentHashMap<>();
    private final AtomicInteger open = new AtomicInteger();
    private final Map<StreamKind, AtomicInteger> openByKind = new EnumMap<>(StreamKind.class);
    private final Map<StreamKind, Counter> sentByKind = new EnumMap<>(StreamKind.class);
    private volatile ExecutorService sender;
    private volatile ScheduledExecutorService checker;
    private volatile boolean running;
    private volatile boolean ready;
    private volatile boolean everReady;

    public LiveStreams(LiveUpdatesProperties properties, Clock clock, MeterRegistry meters) {
        this.properties = properties;
        this.clock = clock;
        this.meters = meters;
        for (StreamKind kind : StreamKind.values()) {
            AtomicInteger count = new AtomicInteger();
            openByKind.put(kind, count);
            Gauge.builder("live.streams.open", count, AtomicInteger::get)
                    .description("Live update streams open on this server")
                    .tag("stream", kind.tag())
                    .register(meters);
            sentByKind.put(kind, Counter.builder("live.events.sent")
                    .description("Events written to live update streams")
                    .tag("stream", kind.tag())
                    .register(meters));
        }
    }

    public static String orderKey(UUID orderId) {
        return "order:" + orderId;
    }

    public static String riderKey(UUID riderId) {
        return "rider:" + riderId;
    }

    public static String storeKey(UUID storeId) {
        return "store:" + storeId;
    }

    /**
     * Opens a stream for the account, listening on the keys, and ending by the time the access token expires (null
     * when the caller has no token, as in tests). Nothing is written until the caller starts it with its snapshot.
     */
    public Result<LiveStream, OpenFailure> open(StreamKind kind, UUID accountId, Set<String> keys, StreamView view,
                                                Instant tokenExpiresAt) {
        if (!running || !ready) {
            return refused(OpenFailure.NOT_READY);
        }
        if (perAccount.merge(accountId, 1, Integer::sum) > properties.maxStreamsPerAccount()) {
            perAccount.computeIfPresent(accountId, (id, count) -> count <= 1 ? null : count - 1);
            return refused(OpenFailure.TOO_MANY_FOR_ACCOUNT);
        }
        if (open.incrementAndGet() > properties.maxStreams()) {
            open.decrementAndGet();
            perAccount.computeIfPresent(accountId, (id, count) -> count <= 1 ? null : count - 1);
            return refused(OpenFailure.SERVER_FULL);
        }
        Instant now = clock.instant();
        Duration longest = properties.maxStreamDuration();
        Duration duration = longest.minus(longest.dividedBy(10).multipliedBy(
                ThreadLocalRandom.current().nextInt(1001)).dividedBy(1000));
        Instant closeAt = now.plus(duration);
        CloseReason closeAtReason = CloseReason.MAX_DURATION;
        if (tokenExpiresAt != null && tokenExpiresAt.isBefore(closeAt)) {
            closeAt = tokenExpiresAt;
            closeAtReason = CloseReason.ACCESS_TOKEN_EXPIRING;
        }
        long reconnectMillis = properties.reconnectDelay().toMillis()
                + ThreadLocalRandom.current().nextLong(properties.reconnectDelay().toMillis() + 1);
        // The container's own timeout comes a minute after the stream's end, in case the check thread is late
        SseEmitter emitter = new SseEmitter(Math.max(Duration.between(now, closeAt).toMillis(), 0) + 60_000);
        LiveStream stream = new LiveStream(kind, accountId, keys, emitter, view, closeAt, closeAtReason,
                reconnectMillis, properties.queueSize(), sender, this);
        emitter.onCompletion(stream::endedByContainer);
        emitter.onTimeout(() -> {
            stream.endedByContainer();
            emitter.complete();
        });
        emitter.onError(error -> stream.endedByContainer());
        all.add(stream);
        for (String key : keys) {
            byKey.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet()).add(stream);
        }
        openByKind.get(kind).incrementAndGet();
        meters.counter("live.streams.opened", "stream", kind.tag()).increment();
        return Result.success(stream);
    }

    /** Hands the update to every stream listening on the key. Called on the Kafka consumer's thread. */
    public void publish(String key, Object update) {
        Set<LiveStream> streams = byKey.get(key);
        if (streams != null) {
            for (LiveStream stream : streams) {
                stream.offer(update);
            }
        }
    }

    /** The consumer has its partitions, positioned at the end of each. */
    public void updatesFlowing() {
        if (everReady && !ready) {
            log.warn("Live updates resumed after the Kafka consumer lost its partitions; {} streams reconnect",
                    open.get());
            closeAll(CloseReason.UPDATES_INTERRUPTED);
        }
        everReady = true;
        ready = true;
    }

    /** The consumer lost its partitions; no new streams until it has them again. */
    public void updatesStopped() {
        ready = false;
    }

    public boolean isReady() {
        return running && ready;
    }

    public int openStreams() {
        return open.get();
    }

    /** Ends streams whose time is up and sends heartbeats on quiet ones. Runs every second on its own thread. */
    public void checkStreams() {
        Instant now = clock.instant();
        long heartbeatNanos = properties.heartbeatInterval().toNanos();
        for (LiveStream stream : all) {
            stream.check(now, heartbeatNanos);
        }
    }

    void sent(LiveStream stream) {
        sentByKind.get(stream.kind()).increment();
    }

    /** Takes the stream out; reason is null for one discarded before it was started. Safe to call more than once. */
    void remove(LiveStream stream, CloseReason reason) {
        if (!stream.markRemoved()) {
            return;
        }
        all.remove(stream);
        for (String key : stream.keys()) {
            byKey.computeIfPresent(key, (k, streams) -> {
                streams.remove(stream);
                return streams.isEmpty() ? null : streams;
            });
        }
        if (reason != null) {
            meters.counter("live.streams.closed", "stream", stream.kind().tag(), "reason", reason.tag()).increment();
        }
        perAccount.computeIfPresent(stream.accountId(), (id, count) -> count <= 1 ? null : count - 1);
        openByKind.get(stream.kind()).decrementAndGet();
        open.decrementAndGet();
    }

    private Result<LiveStream, OpenFailure> refused(OpenFailure failure) {
        meters.counter("live.streams.refused", "reason", failure.name().toLowerCase().replace('_', '-')).increment();
        return Result.failure(failure);
    }

    private void closeAll(CloseReason reason) {
        for (LiveStream stream : all) {
            stream.close(reason);
        }
    }

    @Override
    public void start() {
        AtomicInteger threads = new AtomicInteger();
        sender = new ThreadPoolExecutor(properties.senderThreads(), properties.senderThreads(), 0, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "live-updates-sender-" + threads.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
        checker = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "live-updates-check");
            thread.setDaemon(true);
            return thread;
        });
        checker.scheduleWithFixedDelay(this::checkSafely, CHECK_INTERVAL.toMillis(), CHECK_INTERVAL.toMillis(),
                TimeUnit.MILLISECONDS);
        running = true;
    }

    private void checkSafely() {
        try {
            checkStreams();
        } catch (RuntimeException e) {
            log.error("Checking live update streams failed", e);
        }
    }

    /** Tells every client to reconnect, waits a little for the messages to go out, then stops the threads. */
    @Override
    public void stop() {
        running = false;
        int streams = open.get();
        closeAll(CloseReason.SERVER_STOPPING);
        long deadline = System.nanoTime() + STOP_WAIT.toNanos();
        while (open.get() > 0 && System.nanoTime() < deadline) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (streams > 0) {
            log.info("Live updates stopping: told {} streams to reconnect, {} still open", streams, open.get());
        }
        checker.shutdownNow();
        sender.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Stops before everything else, the web server's graceful shutdown included, which would wait for the streams. */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
