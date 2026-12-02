package com.binaydungdung.quickcommerce.catalog.api;

/** A category with no parent is a top-level category. Only a top-level category can be a parent. */
public record AddCategoryCommand(String name, CategoryId parentId) {
}