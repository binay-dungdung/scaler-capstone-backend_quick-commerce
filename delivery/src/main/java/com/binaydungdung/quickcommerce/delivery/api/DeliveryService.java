package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.List;
import java.util.Optional;

/**
 * The way of each packed order to the customer. A delivery starts when the store packs the order, and is given to the
 * store's AVAILABLE rider who has waited longest, at once or as soon as one is free. The rider picks the order up,
 * which moves it to OUT_FOR_DELIVERY, and delivers it, which moves it to DELIVERED and frees the rider for the next.
 */
public interface DeliveryService {

    /** The delivery the rider is working on, with its order; empty when they have none. */
    Optional<RiderDelivery> findCurrentDelivery(AccountId riderId);

    /** The rider has the order. Picking up twice changes nothing. */
    Result<DeliveryDetails, DeliveryChangeFailure> pickUp(AccountId riderId, OrderId orderId);

    /** The customer has the order. Delivering twice changes nothing. */
    Result<DeliveryDetails, DeliveryChangeFailure> deliver(AccountId riderId, OrderId orderId);

    /** The store's deliveries that are not delivered yet, the earliest packed first. */
    List<DeliveryDetails> listActiveDeliveries(StoreId storeId);

    /** The delivery of the customer's order; empty when the order is not theirs or is not packed yet. */
    Optional<DeliveryTracking> trackDelivery(AccountId customerId, OrderId orderId);

    /**
     * The store that delivers to the location now and how long an order placed now would take to arrive. Fails like
     * finding the serving store does, with NotServiceable or StoreClosed.
     */
    Result<ServingStoreEstimate, ServiceabilityFailure> estimateDelivery(GeoPoint destination);
}
