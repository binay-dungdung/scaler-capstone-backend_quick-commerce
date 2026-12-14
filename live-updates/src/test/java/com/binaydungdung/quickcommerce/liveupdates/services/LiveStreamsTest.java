package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates;
import com.binaydungdung.quickcommerce.liveupdates.configs.LiveUpdatesProperties;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The streams of one server, with views that record what they were given. Nothing reads the streams' emitters here:
 * before a request takes them, they keep what is sent. The controller tests read what clients get.
 */
class LiveStreamsTest {

    private static final UUID BINAY = TestLiveUpdates.BINAY;
    private static final String ORDER_KEY = LiveStreams.orderKey(TestLiveUpdates.ORDER);

    private final MovableClock clock = new MovableClock(TestLiveUpdates.NOW);
    private final MeterRegistry meters = new SimpleMeterRegistry();
    private LiveStreams streams;

    @BeforeEach
    void setUp() {
        streams = new LiveStreams(new LiveUpdatesProperties(Duration.ofSeconds(15), Duration.ofMinutes(30), 3, 2, 10,
                2, Duration.ofSeconds(3)), clock, meters);
        streams.start();
        streams.updatesFlowing();
    }

    @AfterEach
    void tearDown() {
        if (streams.isRunning()) {
            streams.stop();
        }
    }

    @Test
    void openWhenConsumerHasNoPartitionsShouldRefuse() {
        streams.updatesStopped();

        assertThat(open(BINAY, new RecordingView())).isEqualTo(Result.failure(OpenFailure.NOT_READY));
        assertThat(meters.counter("live.streams.refused", "reason", "not-ready").count()).isEqualTo(1);
    }

    @Test
    void openWhenAccountHasMostStreamsShouldRefuseUntilOneEnds() {
        LiveStream first = opened(BINAY, new RecordingView());
        opened(BINAY, new RecordingView());

        assertThat(open(BINAY, new RecordingView())).isEqualTo(Result.failure(OpenFailure.TOO_MANY_FOR_ACCOUNT));
        first.discard();
        assertThat(open(BINAY, new RecordingView()).isSuccess()).isTrue();
        assertThat(streams.openStreams()).isEqualTo(2);
    }

    @Test
    void openWhenServerIsFullShouldRefuse() {
        opened(UUID.randomUUID(), new RecordingView());
        opened(UUID.randomUUID(), new RecordingView());
        opened(UUID.randomUUID(), new RecordingView());

        assertThat(open(BINAY, new RecordingView())).isEqualTo(Result.failure(OpenFailure.SERVER_FULL));
        assertThat(streams.openStreams()).isEqualTo(3);
        assertThat(open(BINAY, new RecordingView())).as("the account's count was given back")
                .isEqualTo(Result.failure(OpenFailure.SERVER_FULL));
    }

    @Test
    void publishShouldReachOnlyStreamsOnTheKeyAndComeAfterSnapshot() {
        RecordingView following = new RecordingView();
        RecordingView other = new RecordingView();
        LiveStream stream = opened(BINAY, following);
        opened(UUID.randomUUID(), other, LiveStreams.orderKey(UUID.randomUUID())).start(List.of());

        streams.publish(ORDER_KEY, "placed while the snapshot was read");
        stream.start(List.of("snapshot"));
        streams.publish(ORDER_KEY, "picked");

        eventually(() -> assertThat(following.updates)
                .containsExactly("snapshot", "placed while the snapshot was read", "picked"));
        assertThat(other.updates).isEmpty();
        assertThat(meters.counter("live.events.sent", "stream", "order").count()).isEqualTo(3);
    }

    @Test
    void offerWhenClientFallsTooFarBehindShouldEndStream() {
        LiveStream stream = opened(BINAY, new RecordingView());

        for (int i = 0; i <= 10; i++) {
            streams.publish(ORDER_KEY, "update " + i);
        }
        stream.start(List.of());

        eventually(() -> {
            assertThat(streams.openStreams()).isZero();
            assertThat(closed("too-slow")).isEqualTo(1);
        });
    }

    @Test
    void checkStreamsWhenAccessTokenExpiresShouldEndStream() {
        Instant expiresAt = TestLiveUpdates.NOW.plus(Duration.ofMinutes(10));
        streams.open(StreamKind.ORDER, BINAY, Set.of(ORDER_KEY), new RecordingView(), expiresAt)
                .fold(stream -> stream, failure -> null).start(List.of());

        clock.moveTo(expiresAt.minusSeconds(1));
        streams.checkStreams();
        assertThat(streams.openStreams()).isEqualTo(1);
        clock.moveTo(expiresAt);
        streams.checkStreams();

        eventually(() -> assertThat(streams.openStreams()).isZero());
        assertThat(closed("access-token-expiring")).isEqualTo(1);
    }

    @Test
    void checkStreamsWhenLongestDurationPassesShouldEndStream() {
        opened(BINAY, new RecordingView()).start(List.of());

        clock.moveBy(Duration.ofMinutes(26));
        streams.checkStreams();
        assertThat(streams.openStreams()).as("not before nine tenths of the time").isEqualTo(1);
        clock.moveBy(Duration.ofMinutes(4));
        streams.checkStreams();

        eventually(() -> assertThat(streams.openStreams()).isZero());
        assertThat(closed("max-duration")).isEqualTo(1);
    }

    @Test
    void updatesFlowingAfterConsumerLostPartitionsShouldEndEveryStream() {
        opened(BINAY, new RecordingView()).start(List.of());

        streams.updatesStopped();
        assertThat(streams.isReady()).isFalse();
        streams.updatesFlowing();

        eventually(() -> assertThat(streams.openStreams()).isZero());
        assertThat(closed("updates-interrupted")).isEqualTo(1);
        assertThat(streams.isReady()).isTrue();
    }

    @Test
    void stopShouldEndEveryStreamAndRefuseNewOnes() {
        opened(BINAY, new RecordingView()).start(List.of());
        opened(UUID.randomUUID(), new RecordingView());

        streams.stop();

        assertThat(streams.openStreams()).isZero();
        assertThat(closed("server-stopping")).isEqualTo(2);
        assertThat(open(BINAY, new RecordingView())).isEqualTo(Result.failure(OpenFailure.NOT_READY));
    }

    @Test
    void finishedViewShouldSendLastEventAndEndStream() {
        RecordingView view = new RecordingView();
        view.finishOn = "delivered";
        opened(BINAY, view).start(List.of("snapshot"));

        streams.publish(ORDER_KEY, "delivered");
        streams.publish(ORDER_KEY, "after the end");

        eventually(() -> assertThat(streams.openStreams()).isZero());
        assertThat(view.updates).containsExactly("snapshot", "delivered");
        assertThat(closed("finished")).isEqualTo(1);
    }

    @Test
    void openStreamsGaugeShouldCountByStream() {
        opened(BINAY, new RecordingView());

        assertThat(meters.get("live.streams.open").tag("stream", "order").gauge().value()).isEqualTo(1);
        assertThat(meters.get("live.streams.open").tag("stream", "rider").gauge().value()).isZero();
    }

    private Result<LiveStream, OpenFailure> open(UUID account, StreamView view) {
        return streams.open(StreamKind.ORDER, account, Set.of(ORDER_KEY), view, null);
    }

    private LiveStream opened(UUID account, StreamView view) {
        return opened(account, view, ORDER_KEY);
    }

    private LiveStream opened(UUID account, StreamView view, String key) {
        return streams.open(StreamKind.ORDER, account, Set.of(key), view, null)
                .fold(stream -> stream, failure -> {
                    throw new AssertionError("Not opened: " + failure);
                });
    }

    private double closed(String reason) {
        return meters.counter("live.streams.closed", "stream", "order", "reason", reason).count();
    }

    /** Shows every update as one event, and finishes after finishOn. */
    private static final class RecordingView implements StreamView {

        private final List<Object> updates = new CopyOnWriteArrayList<>();
        private volatile Object finishOn;
        private volatile boolean finished;

        @Override
        public List<LiveEvent> render(Object update) {
            updates.add(update);
            finished = update.equals(finishOn);
            return List.of(new LiveEvent("test", null, update.toString()));
        }

        @Override
        public boolean finished() {
            return finished;
        }

        @Override
        public LiveEvent lastEvent() {
            return new LiveEvent("end", null, "done");
        }
    }
}
