package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;

import java.time.Instant;

/** Takes the points a rider's app sends while on a shift. */
public interface RiderLocationService {

    /**
     * Publishes where the rider is now as {@link RiderLocationRecorded}; a consumer of that stream keeps the last
     * point for customers to follow their order. If Kafka does not take it, the point is kept straight away instead,
     * so tracking still works while Kafka is down. Returns false when the account is not a rider.
     */
    boolean shareLocation(AccountId accountId, GeoPoint location);

    /**
     * Keeps where the rider was at the given time as their last point, unless a newer point is kept already, so points
     * that arrive late or twice change nothing. Returns false when it is not a rider or the point is older.
     */
    boolean keepLocation(AccountId accountId, GeoPoint location, Instant at);
}
