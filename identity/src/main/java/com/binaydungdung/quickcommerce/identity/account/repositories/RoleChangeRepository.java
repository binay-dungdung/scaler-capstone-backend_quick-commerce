package com.binaydungdung.quickcommerce.identity.account.repositories;

import com.binaydungdung.quickcommerce.identity.account.models.RoleChange;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RoleChangeRepository extends JpaRepository<RoleChange, UUID> {

    /** Newest first; two changes in the same instant are ordered by id, so the order does not change between reads. */
    List<RoleChange> findByAccountIdOrderByChangedAtDescIdDesc(UUID accountId, Pageable page);
}
