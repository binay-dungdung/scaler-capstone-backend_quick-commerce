package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;

/** Takes the points a rider's app sends while on a shift. */
public interface RiderLocationService {

    /**
     * Publishes where the rider is now as {@link RiderLocationRecorded}; a consumer of that stream keeps the last
     * point for customers to follow their order. If Kafka does not take it, the point is kept straight away instead,
     * so tracking still works while Kafka is down. Returns false when the account is not a rider.
     */
    boolean shareLocation(AccountId accountId, GeoPoint location);
}
