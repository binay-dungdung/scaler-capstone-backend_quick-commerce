package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.Role;
import com.binaydungdung.quickcommerce.identity.api.RoleChangeDetails;
import com.binaydungdung.quickcommerce.identity.api.RoleChangeKind;

import java.time.Instant;
import java.util.UUID;

public record RoleChangeResponse(Role role, RoleChangeKind change, UUID changedBy, Instant changedAt) {

    public static RoleChangeResponse of(RoleChangeDetails change) {
        return new RoleChangeResponse(change.role(), change.change(), change.changedBy().value(), change.changedAt());
    }
}
