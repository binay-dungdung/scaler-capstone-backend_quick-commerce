package com.binaydungdung.quickcommerce.storenetwork.repositories;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.models.DarkStore;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface DarkStoreRepository extends JpaRepository<DarkStore, UUID> {

    double METERS_PER_DEGREE_OF_LATITUDE = 111_195.0;

    /**
     * Active stores, each once with its opening hours, inside a box around the location that reaches {@code meters}
     * in every direction. The box only narrows the search with the partial index on latitude and longitude: a store
     * in its corner can still be further away than {@code meters}, so callers check the real distance. Near a pole,
     * or where the box would cross the 180th meridian, every longitude is searched.
     */
    default List<DarkStore> findActiveNear(GeoPoint location, double meters) {
        double latitudeDelta = meters / METERS_PER_DEGREE_OF_LATITUDE;
        double minLatitude = location.latitude() - latitudeDelta;
        double maxLatitude = location.latitude() + latitudeDelta;
        double minLongitude = -180;
        double maxLongitude = 180;
        if (minLatitude > -90 && maxLatitude < 90) {
            double longitudeDelta = latitudeDelta / Math.cos(Math.toRadians(Math.max(
                    Math.abs(minLatitude), Math.abs(maxLatitude))));
            if (location.longitude() - longitudeDelta >= -180 && location.longitude() + longitudeDelta <= 180) {
                minLongitude = location.longitude() - longitudeDelta;
                maxLongitude = location.longitude() + longitudeDelta;
            }
        }
        return findActiveInside(minLatitude, maxLatitude, minLongitude, maxLongitude);
    }

    /** The status is a literal, not a parameter, so Postgres can always use the partial index on active stores. */
    @Query("""
            select s from DarkStore s left join fetch s.openingHours
            where s.status = com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus.ACTIVE
              and s.latitude between :minLatitude and :maxLatitude
              and s.longitude between :minLongitude and :maxLongitude""")
    List<DarkStore> findActiveInside(@Param("minLatitude") double minLatitude,
                                     @Param("maxLatitude") double maxLatitude,
                                     @Param("minLongitude") double minLongitude,
                                     @Param("maxLongitude") double maxLongitude);
}