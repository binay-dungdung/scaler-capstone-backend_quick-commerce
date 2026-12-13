package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionListener;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * A rider's account is not deleted while the rider has an order in hand: someone must still deliver it. The rider row
 * is locked first, as everywhere a rider and a delivery are both locked, so a pickup at the same moment either commits
 * first and is seen here, or waits for the deletion and then finds no rider. An order assigned but not picked up does
 * not block: taking the RIDER role away, which the deletion does, gives it to another rider.
 */
@Component
public class RiderAccountDeletionListener implements AccountDeletionListener {

    private final RiderRepository riders;
    private final DeliveryRepository deliveries;

    public RiderAccountDeletionListener(RiderRepository riders, DeliveryRepository deliveries) {
        this.riders = riders;
        this.deliveries = deliveries;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AccountDeletionBlocker> checkDeletion(AccountId accountId) {
        if (riders.lockById(accountId.value()).isEmpty()) {
            return Optional.empty();
        }
        boolean orderInHand = deliveries.findActiveByRiderId(accountId.value())
                .filter(delivery -> delivery.getStatus() == DeliveryStatus.PICKED_UP)
                .isPresent();
        if (orderInHand) {
            return Optional.of(new AccountDeletionBlocker("RIDER_ON_DELIVERY",
                    "The rider has picked up an order; deliver it first"));
        }
        return Optional.empty();
    }

    @Override
    public void accountDeleted(AccountId accountId) {
        // The rider row goes with the RIDER role, through RiderRoleListener; finished deliveries stay as records.
    }
}
