package com.binaydungdung.quickcommerce.inventory.domain;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.util.UUID;

/**
 * Lets Spring Data tell a new entity from a stored one when our own code sets the id, so saving a new reservation or
 * stock movement is a single INSERT without a SELECT first. The same class as in identity, store-network and catalog:
 * each module keeps its own copy, because shared-domain has no JPA.
 */
@MappedSuperclass
abstract class NewEntityTracking implements Persistable<UUID> {

    @Transient
    private boolean persisted;

    @Override
    public boolean isNew() {
        return !persisted;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        persisted = true;
    }
}