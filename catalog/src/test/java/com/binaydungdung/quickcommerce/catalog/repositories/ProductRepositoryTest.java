package com.binaydungdung.quickcommerce.catalog.repositories;

import com.binaydungdung.quickcommerce.catalog.models.Category;
import com.binaydungdung.quickcommerce.catalog.models.Product;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.NOW;
import static com.binaydungdung.quickcommerce.catalog.TestCatalog.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ProductRepositoryTest {

    @Autowired
    private ProductRepository repository;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    private Category milk;
    private Category curd;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "catalog");
    }

    @BeforeEach
    void addCategories() {
        Category dairy = categories.save(Category.topLevel("Dairy, Bread and Eggs", NOW));
        milk = categories.save(Category.subcategoryOf(dairy, "Milk", NOW));
        curd = categories.save(Category.subcategoryOf(dairy, "Curd", NOW));
        entityManager.flush();
    }

    @Test
    void findByIdWhenSavedShouldReturnProductWithPrices() {
        Product saved = save("Amul Taaza Toned Milk", "Amul", milk);

        Product found = repository.findById(saved.getId()).orElseThrow();
        assertThat(found.getName()).isEqualTo("Amul Taaza Toned Milk");
        assertThat(found.getBrand()).isEqualTo("Amul");
        assertThat(found.getPackSize()).isEqualTo("500 ml");
        assertThat(found.getCategoryId()).isEqualTo(milk.getId());
        assertThat(found.mrp()).isEqualTo(rupees("29.00"));
        assertThat(found.price()).isEqualTo(rupees("27.50"));
        assertThat(found.getMaxPerOrder()).isEqualTo(5);
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.isNew()).isFalse();
    }

    @Test
    void findActiveInCategoriesShouldReturnByNameIgnoringCase() {
        Product toned = save("toned milk", null, milk);
        Product buffalo = save("Buffalo Milk", null, milk);
        Product dahi = save("Dahi", null, curd);
        Product hidden = save("Cow Milk", null, milk);
        deactivate(hidden);

        Slice<Product> both = repository.findActiveInCategories(List.of(milk.getId(), curd.getId()),
                PageRequest.of(0, 10));
        assertThat(both.getContent()).extracting(Product::getId)
                .containsExactly(buffalo.getId(), dahi.getId(), toned.getId());
        assertThat(both.hasNext()).isFalse();

        assertThat(repository.findActiveInCategories(List.of(curd.getId()), PageRequest.of(0, 10)).getContent())
                .extracting(Product::getId).containsExactly(dahi.getId());
    }

    @Test
    void findActiveInCategoriesShouldSayWhetherThereIsAnotherPage() {
        save("A Milk", null, milk);
        save("B Milk", null, milk);
        Product third = save("C Milk", null, milk);

        Slice<Product> first = repository.findActiveInCategories(List.of(milk.getId()), PageRequest.of(0, 2));
        Slice<Product> second = repository.findActiveInCategories(List.of(milk.getId()), PageRequest.of(1, 2));

        assertThat(first.getContent()).hasSize(2);
        assertThat(first.hasNext()).isTrue();
        assertThat(second.getContent()).extracting(Product::getId).containsExactly(third.getId());
        assertThat(second.hasNext()).isFalse();
    }

    @Test
    void searchActiveShouldMatchWordStartsInNameOrBrand() {
        Product amul = save("Taaza Toned Milk", "Amul", milk);
        Product nandini = save("Nandini Toned Milk", null, milk);
        save("Mishti Doi", "Mother Dairy", curd);

        assertThat(search("ton mil")).containsExactlyInAnyOrder(amul.getId(), nandini.getId());
        assertThat(search("amu")).containsExactly(amul.getId());
        assertThat(search("AMUL milk")).containsExactly(amul.getId());
        assertThat(search("milk doi")).isEmpty();
        assertThat(search("ilk")).isEmpty();
    }

    @Test
    void searchActiveShouldKeepOnlyLettersAndDigits() {
        Product amul = save("Taaza Toned Milk", "Amul", milk);

        assertThat(search("amul,  milk!")).containsExactly(amul.getId());
        assertThat(search("milk' | !x:* & (")).isEmpty();
        assertThat(search("!!! ...")).isEmpty();
        assertThat(search("")).isEmpty();
    }

    @Test
    void searchActiveWhenTextIsInOtherScriptShouldFindWords() {
        Product doodh = save("दूध Toned", null, milk);

        assertThat(search("दूध")).containsExactly(doodh.getId());
    }

    @Test
    void searchActiveShouldSkipInactiveProductsAndPageByOffset() {
        Product first = save("A Milk", null, milk);
        Product second = save("B Milk", null, milk);
        deactivate(save("C Milk", null, milk));

        assertThat(repository.searchActive("milk", 0, 1)).extracting(Product::getId).containsExactly(first.getId());
        assertThat(repository.searchActive("milk", 1, 5)).extracting(Product::getId).containsExactly(second.getId());
    }

    @Test
    void saveWhenPriceAboveMrpShouldBeRejectedByDatabase() {
        Product product = save("Toned Milk", null, milk);

        assertThatThrownBy(() -> jdbc.update("UPDATE catalog.products SET price_amount = 30 WHERE id = ?",
                product.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void saveWhenCategoryIsUnknownShouldBeRejectedByDatabase() {
        Product product = save("Toned Milk", null, milk);

        assertThatThrownBy(() -> jdbc.update("UPDATE catalog.products SET category_id = ? WHERE id = ?",
                UUID.randomUUID(), product.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findByIdAndActiveTrueWhenInactiveShouldReturnEmpty() {
        Product product = save("Toned Milk", null, milk);
        deactivate(product);

        assertThat(repository.findByIdAndActiveTrue(product.getId())).isEmpty();
        assertThat(repository.findByIdAndActiveTrue(UUID.randomUUID())).isEmpty();
    }

    private List<UUID> search(String text) {
        return repository.searchActive(text, 0, 10).stream().map(Product::getId).toList();
    }

    private Product save(String name, String brand, Category category) {
        Product product = Product.create(name, brand, null, "500 ml", category, rupees("29"), rupees("27.50"), 5,
                NOW);
        repository.save(product);
        entityManager.flush();
        entityManager.clear();
        return product;
    }

    private void deactivate(Product product) {
        jdbc.update("UPDATE catalog.products SET active = false WHERE id = ?", product.getId());
    }
}