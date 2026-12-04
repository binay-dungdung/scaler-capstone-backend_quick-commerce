package com.binaydungdung.quickcommerce.inventory.repository;

import com.binaydungdung.quickcommerce.inventory.domain.StockMovement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

    List<StockMovement> findByStoreIdAndProductIdOrderByCreatedAt(UUID storeId, UUID productId);

    List<StockMovement> findByReservationId(UUID reservationId);
}