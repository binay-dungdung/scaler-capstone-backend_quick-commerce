package com.binaydungdung.quickcommerce.catalog.api;

/** The parent is null for a top-level category. */
public record CategoryDetails(CategoryId id, String name, CategoryId parentId) {
}