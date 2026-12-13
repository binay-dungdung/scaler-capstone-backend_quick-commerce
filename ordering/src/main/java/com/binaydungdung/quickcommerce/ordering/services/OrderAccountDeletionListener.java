package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionListener;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.ordering.repositories.CheckoutRepository;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

/**
 * An account is not deleted while it has an order on its way: the store and the rider still need its address, and
 * its payment may still be refunded. Its open checkout is ended first and its units given back, with the checkout row
 * locked, so an order being placed from it at the same moment either commits first, and then counts as open here, or
 * waits and finds the checkout ended. Once deleted, the address of every order and checkout is erased; the orders
 * stay as records of sales.
 */
@Component
public class OrderAccountDeletionListener implements AccountDeletionListener {

    static final String ERASED_ADDRESS = "Removed when the account was deleted";

    private static final Logger log = LoggerFactory.getLogger(OrderAccountDeletionListener.class);

    private final OrderRepository orders;
    private final CheckoutRepository checkouts;
    private final InventoryService inventory;
    private final Clock clock;

    public OrderAccountDeletionListener(OrderRepository orders, CheckoutRepository checkouts,
                                        InventoryService inventory, Clock clock) {
        this.orders = orders;
        this.checkouts = checkouts;
        this.inventory = inventory;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AccountDeletionBlocker> checkDeletion(AccountId accountId) {
        checkouts.lockOpenByAccountId(accountId.value()).ifPresent(checkout -> {
            checkout.markReplaced(clock.instant());
            checkouts.flush();
            inventory.releaseReservation(new ReservationId(checkout.getReservationId()));
            log.info("Checkout {} was ended because its account is being deleted", checkout.getId());
        });
        if (orders.hasOpenOrders(accountId.value())) {
            return Optional.of(new AccountDeletionBlocker("ACCOUNT_HAS_OPEN_ORDERS", "The account has orders that "
                    + "are not delivered or cancelled yet; cancel them or wait until they are delivered"));
        }
        return Optional.empty();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void accountDeleted(AccountId accountId) {
        int erased = orders.eraseAddresses(accountId.value(), ERASED_ADDRESS);
        checkouts.eraseAddresses(accountId.value(), ERASED_ADDRESS);
        log.info("Erased the delivery address of {} orders of deleted account {}", erased, accountId.value());
    }
}
