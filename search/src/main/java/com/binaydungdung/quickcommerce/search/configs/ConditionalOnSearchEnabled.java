package com.binaydungdung.quickcommerce.search.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Creates a search bean only while search.enabled is true, which is the default. The main server sets it to false
 * when the search server runs search on its own, so the main server then serves no search endpoint, reads no search
 * events and leaves the index alone.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@ConditionalOnProperty(name = "search.enabled", havingValue = "true", matchIfMissing = true)
public @interface ConditionalOnSearchEnabled {
}
