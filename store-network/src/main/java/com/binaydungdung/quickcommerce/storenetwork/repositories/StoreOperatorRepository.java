package com.binaydungdung.quickcommerce.storenetwork.repositories;

import com.binaydungdung.quickcommerce.storenetwork.models.StoreOperator;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoreOperatorRepository extends JpaRepository<StoreOperator, UUID> {

    boolean existsByStoreIdAndAccountId(UUID storeId, UUID accountId);

    Optional<StoreOperator> findByStoreIdAndAccountId(UUID storeId, UUID accountId);

    List<StoreOperator> findByStoreIdOrderByAssignedAtAscIdAsc(UUID storeId);

    @Query("select o.storeId from StoreOperator o where o.accountId = :accountId order by o.assignedAt, o.storeId")
    List<UUID> findStoreIdsByAccountId(@Param("accountId") UUID accountId);

    /** Adds the row unless the operator already runs the store; two requests at once add it once. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO storenetwork.store_operators (id, store_id, account_id, assigned_by, assigned_at)
            VALUES (:id, :storeId, :accountId, :assignedBy, :assignedAt)
            ON CONFLICT (store_id, account_id) DO NOTHING""")
    int insertIfAbsent(@Param("id") UUID id, @Param("storeId") UUID storeId, @Param("accountId") UUID accountId,
                       @Param("assignedBy") UUID assignedBy, @Param("assignedAt") Instant assignedAt);

    @Modifying
    @Query("delete from StoreOperator o where o.storeId = :storeId and o.accountId = :accountId")
    int deleteByStoreIdAndAccountId(@Param("storeId") UUID storeId, @Param("accountId") UUID accountId);

    @Modifying
    @Query("delete from StoreOperator o where o.accountId = :accountId")
    int deleteByAccountId(@Param("accountId") UUID accountId);
}
