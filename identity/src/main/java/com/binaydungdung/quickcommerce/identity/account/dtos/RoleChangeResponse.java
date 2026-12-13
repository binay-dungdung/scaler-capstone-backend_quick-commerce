package com.binaydungdung.quickcommerce.identity.account.dtos;

import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeDetails;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeKind;

import java.time.Instant;
import java.util.UUID;

public record RoleChangeResponse(Role role, RoleChangeKind change, UUID changedBy, Instant changedAt) {

    public static RoleChangeResponse of(RoleChangeDetails change) {
        return new RoleChangeResponse(change.role(), change.change(), change.changedBy().value(), change.changedAt());
    }
}
