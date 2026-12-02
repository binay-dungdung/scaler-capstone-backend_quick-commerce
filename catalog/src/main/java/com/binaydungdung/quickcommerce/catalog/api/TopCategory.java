package com.binaydungdung.quickcommerce.catalog.api;

import java.util.List;

/** A top-level category with its subcategories, sorted by name. */
public record TopCategory(CategoryId id, String name, List<CategoryDetails> subcategories) {
}