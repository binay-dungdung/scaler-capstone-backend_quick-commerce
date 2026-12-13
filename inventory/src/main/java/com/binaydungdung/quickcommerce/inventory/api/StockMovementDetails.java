package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

import java.time.Instant;
import java.util.UUID;

/**
 * One change to a store's stock of a product. writeOffReason is set only for WRITTEN_OFF. reservationId is set for
 * RESERVED, PICKED, RELEASED and EXPIRED. recordedBy is the account that recorded a receipt or write-off, and null for
 * a reservation's movements and for receipts and write-offs recorded before it was kept.
 */
public record StockMovementDetails(UUID id, MovementKind kind, int quantity, WriteOffReason writeOffReason,
                                   ReservationId reservationId, AccountId recordedBy, Instant recordedAt) {
}
