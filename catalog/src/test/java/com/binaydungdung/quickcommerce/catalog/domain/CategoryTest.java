package com.binaydungdung.quickcommerce.catalog.domain;

import org.junit.jupiter.api.Test;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CategoryTest {

    @Test
    void aTopLevelCategoryIsActiveAndHasNoParent() {
        Category category = Category.topLevel("  Dairy, Bread and Eggs ", NOW);

        assertThat(category.getId()).isNotNull();
        assertThat(category.getName()).isEqualTo("Dairy, Bread and Eggs");
        assertThat(category.getParentId()).isNull();
        assertThat(category.isTopLevel()).isTrue();
        assertThat(category.isActive()).isTrue();
        assertThat(category.getCreatedAt()).isEqualTo(NOW);
        assertThat(category.isNew()).isTrue();
    }

    @Test
    void aSubcategoryPointsAtItsParent() {
        Category dairy = Category.topLevel("Dairy, Bread and Eggs", NOW);

        Category milk = Category.subcategoryOf(dairy, "Milk", NOW);

        assertThat(milk.getParentId()).isEqualTo(dairy.getId());
        assertThat(milk.isTopLevel()).isFalse();
    }

    @Test
    void aSubcategoryCannotHaveSubcategories() {
        Category milk = Category.subcategoryOf(Category.topLevel("Dairy, Bread and Eggs", NOW), "Milk", NOW);

        assertThatThrownBy(() -> Category.subcategoryOf(milk, "Toned Milk", NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theNameMustNotBeBlankOrTooLong() {
        assertThatThrownBy(() -> Category.topLevel(" ", NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Category.topLevel(null, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Category.topLevel("x".repeat(101), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Category.topLevel("x".repeat(100), NOW).getName()).hasSize(100);
    }
}