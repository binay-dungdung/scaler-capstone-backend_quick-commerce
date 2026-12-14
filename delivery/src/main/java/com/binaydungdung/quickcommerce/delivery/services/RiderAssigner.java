package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.events.DeliveryEventPublisher;
import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import com.binaydungdung.quickcommerce.delivery.models.Rider;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Gives a store's waiting deliveries to its free riders: the delivery that has waited longest goes to the AVAILABLE
 * rider who has waited longest. It runs whenever an order is packed and whenever a rider becomes free, in that
 * change's transaction. Both rows are taken with SKIP LOCKED, so two transactions never give the same order or the
 * same rider twice, and never wait for each other.
 *
 * <p>Two of those transactions can still miss each other: an order packed while a rider's shift starts, each not yet
 * seeing the other's row. The scheduled run catches those on every instance, every interval.
 *
 * <p>delivery.rider.wait times how long a packed order waited for a rider, recorded once the assignment commits. A
 * growing wait means the store needs more riders on shift.
 */
public class RiderAssigner {

    private static final Logger log = LoggerFactory.getLogger(RiderAssigner.class);

    private final DeliveryRepository deliveries;
    private final RiderRepository riders;
    private final DeliveryEventPublisher deliveryEvents;
    private final TransactionTemplate transactions;
    private final Timer riderWait;
    private final Clock clock;

    public RiderAssigner(DeliveryRepository deliveries, RiderRepository riders, DeliveryEventPublisher deliveryEvents,
                         PlatformTransactionManager transactionManager, MeterRegistry meters, Clock clock) {
        this.deliveries = deliveries;
        this.riders = riders;
        this.deliveryEvents = deliveryEvents;
        this.transactions = new TransactionTemplate(transactionManager);
        this.riderWait = Timer.builder("delivery.rider.wait")
                .description("Time a packed order waited until a rider was given it")
                .serviceLevelObjectives(Duration.ofMinutes(1), Duration.ofMinutes(2), Duration.ofMinutes(5),
                        Duration.ofMinutes(10), Duration.ofMinutes(20))
                .minimumExpectedValue(Duration.ofSeconds(1))
                .maximumExpectedValue(Duration.ofHours(1))
                .register(meters);
        this.clock = clock;
    }

    /** Pairs the store's waiting deliveries with its free riders, in the caller's transaction; returns the pairs. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int assign(UUID storeId) {
        int assigned = 0;
        while (assignOne(storeId)) {
            assigned++;
        }
        return assigned;
    }

    /**
     * Gives back the order a rider was given and has not picked up, after the rider's row is deleted in the caller's
     * transaction, and hands it to the store's next free rider. The delete holds the rider row's lock, so this
     * assigner can no longer give them an order, and any order it gave them before is found here. One they picked up
     * stays theirs.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void giveBackOrder(UUID riderId, UUID storeId) {
        Optional<Delivery> assigned = deliveries.lockAssignedToRider(riderId);
        if (assigned.isPresent()) {
            assigned.get().unassign();
            deliveryEvents.deliveryChanged(assigned.get(), riderId);
            log.info("Rider {} left store {} before picking up their order; it waits for another rider", riderId,
                    storeId);
            assign(storeId);
        }
    }

    /**
     * The delivery is changed, and its event published, before the rider, because changing the rider clears the loaded
     * entities.
     */
    private boolean assignOne(UUID storeId) {
        Optional<Delivery> waiting = deliveries.lockLongestWaiting(storeId);
        if (waiting.isEmpty()) {
            return false;
        }
        Optional<Rider> free = riders.lockLongestAvailable(storeId);
        if (free.isEmpty()) {
            return false;
        }
        Delivery delivery = waiting.get();
        UUID riderId = free.get().getAccountId();
        Instant now = clock.instant();
        delivery.assignTo(riderId, now);
        deliveryEvents.deliveryChanged(delivery, null);
        riders.changeStatus(riderId, RiderStatus.AVAILABLE, RiderStatus.ON_DELIVERY, now);
        recordWaitAfterCommit(Duration.between(delivery.getPackedAt(), now));
        log.info("Order {} at store {} was given to rider {}", delivery.getOrderId(), storeId, riderId);
        return true;
    }

    private void recordWaitAfterCommit(Duration wait) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                riderWait.record(wait);
            }
        });
    }

    @Scheduled(fixedDelayString = "${delivery.rider-assignment.interval:PT15S}",
            initialDelayString = "${delivery.rider-assignment.interval:PT15S}")
    public void runOnSchedule() {
        int assigned = assignWaiting();
        if (assigned > 0) {
            log.info("rider assignment gave out deliveries={}", assigned);
        }
    }

    /** One short transaction per store with waiting deliveries; returns how many were given to riders. */
    public int assignWaiting() {
        int total = 0;
        for (UUID storeId : deliveries.findStoresWithWaiting()) {
            Integer assigned = transactions.execute(status -> assign(storeId));
            total += assigned == null ? 0 : assigned;
        }
        return total;
    }
}
