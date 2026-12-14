package com.binaydungdung.quickcommerce.liveupdates.dtos;

import java.time.Instant;

/** The rider-location event on a customer's stream: where the rider carrying the order said they were, and when. */
public record RiderLocationUpdate(double latitude, double longitude, Instant recordedAt) {
}
