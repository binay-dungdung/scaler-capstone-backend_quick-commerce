package com.binaydungdung.quickcommerce.catalog.api;

public sealed interface AddCategoryFailure {

    /** The parent, or the top level when there is no parent, already has a category with this name. */
    record NameTaken(String name) implements AddCategoryFailure {
    }

    /** No active category has the parent id. */
    record UnknownParent(CategoryId parentId) implements AddCategoryFailure {
    }

    /** The parent is itself a subcategory. Categories go only two levels deep. */
    record ParentIsSubcategory(CategoryId parentId) implements AddCategoryFailure {
    }
}