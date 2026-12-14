package com.binaydungdung.quickcommerce.delivery.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Creates a live tracking bean only while delivery.tracking.enabled is true, which is the default. Live tracking is the
 * riders' location endpoint, the location stream's consumer and the customers' delivery tracking endpoint. The main
 * server sets it to false when the tracking server runs them on its own.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@ConditionalOnProperty(name = "delivery.tracking.enabled", havingValue = "true", matchIfMissing = true)
public @interface ConditionalOnTrackingEnabled {
}
