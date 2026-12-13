package com.binaydungdung.quickcommerce.inventory.repositories;

import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.models.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * A reservation is ended only by the statements here, which change it only while it is still active. If a release
 * and the expiry job end the same reservation at the same moment, one of them changes the row and the other changes
 * nothing, so its units are given back once.
 */
public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    /** Ends the reservation if it is still active, whether or not its hold has run out. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Reservation r set r.status = :endStatus, r.endedAt = :now
            where r.id = :id and r.status = com.binaydungdung.quickcommerce.inventory.api.ReservationStatus.ACTIVE""")
    int end(@Param("id") UUID id, @Param("endStatus") ReservationStatus endStatus, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Reservation r set r.status = :endStatus, r.endedAt = :now
            where r.id = :id and r.status = com.binaydungdung.quickcommerce.inventory.api.ReservationStatus.ACTIVE
            and (r.expiresAt is null or r.expiresAt > :now)""")
    int endWhileHeld(@Param("id") UUID id, @Param("endStatus") ReservationStatus endStatus,
                     @Param("now") Instant now);

    /**
     * Keeps the units held until the reservation is picked or released, if it is still active and its hold has not
     * run out. Doing it again changes nothing. The expiry job never ends it after that, since it looks only at holds
     * that run out.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Reservation r set r.expiresAt = null
            where r.id = :id and r.status = com.binaydungdung.quickcommerce.inventory.api.ReservationStatus.ACTIVE
            and (r.expiresAt is null or r.expiresAt > :now)""")
    int holdUntilEnded(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Reservation r set r.status = :endStatus, r.endedAt = :now
            where r.id in :ids and r.status = com.binaydungdung.quickcommerce.inventory.api.ReservationStatus.ACTIVE""")
    int endAll(@Param("ids") Collection<UUID> ids, @Param("endStatus") ReservationStatus endStatus,
               @Param("now") Instant now);

    /**
     * Locks up to {@code limit} active reservations whose hold ran out, oldest first, and skips any that another
     * instance or a release has locked. The locks last until the caller's transaction ends.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(nativeQuery = true, value = """
            SELECT id FROM inventory.reservations
            WHERE status = 'ACTIVE' AND expires_at <= :now
            ORDER BY expires_at
            LIMIT :limit FOR UPDATE SKIP LOCKED""")
    List<UUID> lockRunOut(@Param("now") Instant now, @Param("limit") int limit);

    /**
     * Deletes up to {@code limit} reservations that ended before the cutoff, with their items. A reservation's stock
     * movements keep its id, so the stock history still says which reservation moved the units. Reservations a
     * request is working on are locked, so they are skipped instead of waited on.
     */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM inventory.reservations WHERE id IN (
                SELECT id FROM inventory.reservations
                WHERE status <> 'ACTIVE' AND ended_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteEndedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}
