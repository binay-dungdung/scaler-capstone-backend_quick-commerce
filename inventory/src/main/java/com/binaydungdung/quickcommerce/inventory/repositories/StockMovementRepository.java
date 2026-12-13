package com.binaydungdung.quickcommerce.inventory.repositories;

import com.binaydungdung.quickcommerce.inventory.models.StockMovement;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

    List<StockMovement> findByStoreIdAndProductIdOrderByCreatedAt(UUID storeId, UUID productId);

    List<StockMovement> findByReservationId(UUID reservationId);

    Slice<StockMovement> findByStoreIdAndProductIdOrderByCreatedAtDescIdDesc(UUID storeId, UUID productId,
                                                                             Pageable pageable);
}