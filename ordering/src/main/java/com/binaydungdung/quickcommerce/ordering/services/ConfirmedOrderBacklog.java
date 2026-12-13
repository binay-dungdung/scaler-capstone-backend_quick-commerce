package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository.ConfirmedOrders;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository.StuckOrder;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Watches for CONFIRMED orders that no store has started picking. A confirmed order is a customer waiting for a
 * delivery promised in minutes, so one left alone means a store that is not looking at its orders, or an operator
 * without the app open. Two gauges carry the alert: ordering.orders.confirmed.stuck, how many orders have been
 * CONFIRMED for longer than stuckAfter, and ordering.orders.confirmed.oldest.age, how long ago the oldest CONFIRMED
 * order was confirmed. While any order is stuck, every check also logs a warning with the longest waiting of them, so
 * whoever gets the alert knows which stores to call.
 * <p>
 * Every instance reads the numbers from the database every checkInterval, so reading the metrics never waits on the
 * database. The age is worked out when it is read, from the oldest order last seen. Until the first check both gauges
 * are NaN (not known yet). If a check fails, the last numbers are kept, so an alert does not stop firing while the
 * database is down.
 */
public class ConfirmedOrderBacklog {

    /** How many stuck orders a warning names. */
    static final int ORDERS_IN_WARNING = 10;

    private static final Logger log = LoggerFactory.getLogger(ConfirmedOrderBacklog.class);

    private final OrderRepository orders;
    private final Duration stuckAfter;
    private final Clock clock;

    private volatile Snapshot last;

    public ConfirmedOrderBacklog(OrderRepository orders, Duration stuckAfter, MeterRegistry meters, Clock clock) {
        this.orders = orders;
        this.stuckAfter = stuckAfter;
        this.clock = clock;
        Gauge.builder("ordering.orders.confirmed.stuck", this, ConfirmedOrderBacklog::stuck)
                .description("CONFIRMED orders that no store has started picking within " + stuckAfter)
                .register(meters);
        TimeGauge.builder("ordering.orders.confirmed.oldest.age", this, TimeUnit.SECONDS,
                        ConfirmedOrderBacklog::oldestAgeSeconds)
                .description("How long ago the oldest CONFIRMED order was confirmed, 0 when there is none")
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${ordering.confirmed-backlog.check-interval:PT1M}",
            initialDelayString = "${ordering.confirmed-backlog.check-interval:PT1M}")
    public void runOnSchedule() {
        check();
    }

    /** Reads how many CONFIRMED orders are stuck and when the oldest was confirmed, and names the stuck ones. */
    public void check() {
        Instant stuckBefore = clock.instant().minus(stuckAfter);
        try {
            ConfirmedOrders confirmed = orders.findConfirmed(stuckBefore);
            last = new Snapshot(confirmed.getStuck(), confirmed.getOldestConfirmedAt());
            if (confirmed.getStuck() > 0) {
                List<StuckOrder> stuck = orders.findStuck(stuckBefore, PageRequest.of(0, ORDERS_IN_WARNING));
                log.warn("{} orders have been CONFIRMED for more than {} without picking starting; longest waiting: {}",
                        confirmed.getStuck(), stuckAfter, stuck.stream()
                                .map(order -> "order " + order.getId() + " at store " + order.getStoreId()
                                        + " confirmed " + order.getConfirmedAt())
                                .collect(Collectors.joining(", ")));
            }
        } catch (DataAccessException e) {
            log.warn("confirmed order backlog check failed, the gauges keep the last numbers", e);
        }
    }

    double stuck() {
        Snapshot snapshot = last;
        return snapshot == null ? Double.NaN : snapshot.stuck();
    }

    double oldestAgeSeconds() {
        Snapshot snapshot = last;
        if (snapshot == null) {
            return Double.NaN;
        }
        if (snapshot.oldestConfirmedAt() == null) {
            return 0;
        }
        Duration age = Duration.between(snapshot.oldestConfirmedAt(), clock.instant());
        return age.isNegative() ? 0 : age.toMillis() / 1000.0;
    }

    private record Snapshot(long stuck, Instant oldestConfirmedAt) {
    }
}
