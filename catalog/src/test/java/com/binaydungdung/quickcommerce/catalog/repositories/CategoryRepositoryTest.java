package com.binaydungdung.quickcommerce.catalog.repositories;

import com.binaydungdung.quickcommerce.catalog.models.Category;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CategoryRepositoryTest {

    @Autowired
    private CategoryRepository repository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "catalog");
    }

    @Test
    void findByIdWhenSavedShouldReturnCategory() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        Category milk = save(Category.subcategoryOf(dairy, "Milk", NOW));

        Category found = repository.findById(milk.getId()).orElseThrow();
        assertThat(found.getName()).isEqualTo("Milk");
        assertThat(found.getParentId()).isEqualTo(dairy.getId());
        assertThat(found.isActive()).isTrue();
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.isNew()).isFalse();
    }

    @Test
    void existsByNameShouldCheckUnderOneParentIgnoringCase() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        save(Category.subcategoryOf(dairy, "Milk", NOW));

        assertThat(repository.existsByParentIdIsNullAndNameIgnoreCase("DAIRY, bread and eggs")).isTrue();
        assertThat(repository.existsByParentIdIsNullAndNameIgnoreCase("Milk")).isFalse();
        assertThat(repository.existsByParentIdAndNameIgnoreCase(dairy.getId(), "milk")).isTrue();
        assertThat(repository.existsByParentIdAndNameIgnoreCase(dairy.getId(), "Curd")).isFalse();
    }

    @Test
    void saveWhenTopLevelNameIsTakenShouldBeRejectedByDatabase() {
        save(Category.topLevel("Snacks", NOW));

        assertThatThrownBy(() -> save(Category.topLevel("SNACKS", NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(CategoryRepository.UNIQUE_NAME_CONSTRAINT);
    }

    @Test
    void saveWhenSubcategoryNameIsTakenUnderParentShouldBeRejectedByDatabase() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        save(Category.subcategoryOf(dairy, "Milk", NOW));

        assertThatThrownBy(() -> save(Category.subcategoryOf(dairy, "milk", NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void saveWhenNameIsUsedUnderDifferentParentsShouldSucceed() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        Category vegan = save(Category.topLevel("Vegan", NOW));

        save(Category.subcategoryOf(dairy, "Milk", NOW));
        save(Category.subcategoryOf(vegan, "Milk", NOW));

        assertThat(repository.count()).isEqualTo(4);
    }

    @Test
    void findActiveIdsWithinShouldReturnCategoryAndActiveSubcategories() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        Category milk = save(Category.subcategoryOf(dairy, "Milk", NOW));
        Category curd = save(Category.subcategoryOf(dairy, "Curd", NOW));
        save(Category.topLevel("Snacks", NOW));
        deactivate(curd);

        assertThat(repository.findActiveIdsWithin(dairy.getId()))
                .containsExactlyInAnyOrder(dairy.getId(), milk.getId());
        assertThat(repository.findActiveIdsWithin(milk.getId())).containsExactly(milk.getId());
        assertThat(repository.findActiveIdsWithin(curd.getId())).isEmpty();
        assertThat(repository.findActiveIdsWithin(UUID.randomUUID())).isEmpty();
    }

    @Test
    void findActiveIdsWithinWhenParentIsInactiveShouldReturnNothing() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        save(Category.subcategoryOf(dairy, "Milk", NOW));
        deactivate(dairy);

        assertThat(repository.findActiveIdsWithin(dairy.getId())).isEmpty();
        assertThat(repository.findByIdAndActiveTrue(dairy.getId())).isEmpty();
    }

    @Test
    void saveWhenCategoryIsItsOwnParentShouldBeRejectedByDatabase() {
        Category dairy = save(Category.topLevel("Dairy, Bread and Eggs", NOW));

        assertThatThrownBy(() -> jdbc.update("UPDATE catalog.categories SET parent_id = id WHERE id = ?",
                dairy.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    private Category save(Category category) {
        repository.saveAndFlush(category);
        entityManager.clear();
        return category;
    }

    private void deactivate(Category category) {
        jdbc.update("UPDATE catalog.categories SET active = false WHERE id = ?", category.getId());
    }
}