package com.binaydungdung.quickcommerce.delivery.domain;

import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A rider at a store. Its key is the rider's account id, so an account is a rider at one store at most. Rows are
 * written and changed only by RiderRepository's statements, which check the state they change in the same statement.
 */
@Entity
@Table(schema = "delivery", name = "riders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Rider {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RiderStatus status;

    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt;

    @Column(name = "added_by", nullable = false, updatable = false)
    private UUID addedBy;

    @Column(name = "added_at", nullable = false, updatable = false)
    private Instant addedAt;

    /** Null until the rider first reports where they are, like lastLongitude and locatedAt. */
    @Column(name = "last_latitude")
    private Double lastLatitude;

    @Column(name = "last_longitude")
    private Double lastLongitude;

    @Column(name = "located_at")
    private Instant locatedAt;
}
