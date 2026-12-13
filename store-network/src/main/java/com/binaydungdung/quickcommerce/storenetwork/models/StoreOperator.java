package com.binaydungdung.quickcommerce.storenetwork.models;

import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A store operator who runs a store, and the platform admin who put them there. */
@Entity
@Table(schema = "storenetwork", name = "store_operators")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StoreOperator extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "assigned_by", nullable = false, updatable = false)
    private UUID assignedBy;

    @Column(name = "assigned_at", nullable = false, updatable = false)
    private Instant assignedAt;

    private StoreOperator(UUID id, UUID storeId, UUID accountId, UUID assignedBy, Instant assignedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.storeId = Objects.requireNonNull(storeId, "storeId must not be null");
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.assignedBy = Objects.requireNonNull(assignedBy, "assignedBy must not be null");
        this.assignedAt = Objects.requireNonNull(assignedAt, "assignedAt must not be null");
    }

    public static StoreOperator assign(UUID storeId, UUID accountId, UUID assignedBy, Instant now) {
        return new StoreOperator(UUID.randomUUID(), storeId, accountId, assignedBy, now);
    }
}
