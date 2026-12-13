package com.binaydungdung.quickcommerce.inventory.services;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReservationExpiryTest {

    private final DefaultInventoryService inventory = mock(DefaultInventoryService.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ReservationExpiry expiry = new ReservationExpiry(inventory, 2, meters);

    @Test
    void expireRunOutWhenBatchIsFullShouldRunAnotherUntilOneIsShort() {
        when(inventory.expireRunOut(2)).thenReturn(2, 2, 1);

        assertThat(expiry.expireRunOut()).isEqualTo(5);

        verify(inventory, times(3)).expireRunOut(2);
        assertThat(meters.get("inventory.reservations.expired").counter().count()).isEqualTo(5);
    }

    @Test
    void expireRunOutWhenFirstBatchIsEmptyShouldEndRun() {
        when(inventory.expireRunOut(2)).thenReturn(0);

        assertThat(expiry.expireRunOut()).isZero();

        verify(inventory, times(1)).expireRunOut(2);
    }
}