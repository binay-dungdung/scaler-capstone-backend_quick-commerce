package com.binaydungdung.quickcommerce.identity.account.models;

import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeKind;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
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
import java.util.Objects;
import java.util.UUID;

/** One role given to or taken from an account, and by whom. Rows are only ever added. */
@Entity
@Table(schema = "identity", name = "role_changes")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RoleChange extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 40)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private RoleChangeKind change;

    @Column(name = "changed_by", nullable = false, updatable = false)
    private UUID changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    private RoleChange(UUID id, UUID accountId, Role role, RoleChangeKind change, UUID changedBy, Instant changedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.role = Objects.requireNonNull(role, "role must not be null");
        this.change = Objects.requireNonNull(change, "change must not be null");
        this.changedBy = Objects.requireNonNull(changedBy, "changedBy must not be null");
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt must not be null");
    }

    public static RoleChange granted(UUID accountId, Role role, UUID changedBy, Instant now) {
        return new RoleChange(UUID.randomUUID(), accountId, role, RoleChangeKind.GRANTED, changedBy, now);
    }

    public static RoleChange revoked(UUID accountId, Role role, UUID changedBy, Instant now) {
        return new RoleChange(UUID.randomUUID(), accountId, role, RoleChangeKind.REVOKED, changedBy, now);
    }
}
