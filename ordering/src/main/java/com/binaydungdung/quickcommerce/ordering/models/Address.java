package com.binaydungdung.quickcommerce.ordering.models;

import com.binaydungdung.quickcommerce.ordering.api.DeliveryAddress;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** The delivery address as stored with a checkout and its order. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Address {

    @Column(name = "address_text", nullable = false, length = DeliveryAddress.MAX_TEXT_LENGTH)
    private String text;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    public Address(DeliveryAddress address) {
        this.text = address.text();
        this.latitude = address.location().latitude();
        this.longitude = address.location().longitude();
    }

    public DeliveryAddress toDeliveryAddress() {
        return new DeliveryAddress(text, new GeoPoint(latitude, longitude));
    }
}