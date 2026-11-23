package com.binaydungdung.quickcommerce.identity.domain;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.util.UUID;

/**
 * Lets Spring Data tell a new entity from a stored one when our own code sets the id.
 *
 * <p>The identity entities create their UUID in their factory methods, so the id is never null.
 * Spring Data's {@code save()} treats an entity that has an id as existing and merges it, which
 * makes Hibernate run a SELECT before every INSERT. Implementing {@link Persistable} makes
 * {@code save()} call {@link #isNew()} instead.
 *
 * <p>An object built by a factory starts as new, so saving it is a single INSERT. The flag is set
 * after the INSERT ({@code @PostPersist}) and when Hibernate loads the row ({@code @PostLoad}), so
 * later saves update the existing row. The flag is {@code @Transient} and has no column.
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