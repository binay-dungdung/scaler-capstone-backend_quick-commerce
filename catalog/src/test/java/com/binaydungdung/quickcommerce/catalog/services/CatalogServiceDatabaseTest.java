package com.binaydungdung.quickcommerce.catalog.services;

import com.binaydungdung.quickcommerce.catalog.api.AddCategoryCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddCategoryFailure;
import com.binaydungdung.quickcommerce.catalog.api.AddProductCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddProductFailure;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.CategoryDetails;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.catalog.api.ProductPage;
import com.binaydungdung.quickcommerce.catalog.api.ProductSummary;
import com.binaydungdung.quickcommerce.catalog.api.TopCategory;
import com.binaydungdung.quickcommerce.catalog.repositories.CategoryRepository;
import com.binaydungdung.quickcommerce.catalog.repositories.ProductRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Clock;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.NOW;
import static com.binaydungdung.quickcommerce.catalog.TestCatalog.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;

/**
 * The service on a real database, at a fixed time. The race test uses the service bean instead, because only a bean
 * has the transaction handling that turns a failed insert into a normal answer.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(DefaultCatalogService.class)
class CatalogServiceDatabaseTest {

    @MockitoSpyBean
    private CategoryRepository categories;
    @Autowired
    private CatalogService catalogService;
    @Autowired
    private ProductRepository products;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    private final RecordingEventPublisher events = new RecordingEventPublisher();
    private DefaultCatalogService service;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "catalog");
    }

    @BeforeEach
    void setUp() {
        service = new DefaultCatalogService(categories, products, events, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void addCategoryShouldAddOnTwoLevels() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());

        assertThat(dairy.parentId()).isNull();
        assertThat(milk.name()).isEqualTo("Milk");
        assertThat(milk.parentId()).isEqualTo(dairy.id());
    }

    @Test
    void addCategoryWhenNameIsTakenShouldRefuseIgnoringCaseAndSpaces() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        addCategory("Milk", dairy.id());

        assertThat(service.addCategory(new AddCategoryCommand(" dairy, bread and eggs ", null)))
                .isEqualTo(Result.failure(new AddCategoryFailure.NameTaken("dairy, bread and eggs")));
        assertThat(service.addCategory(new AddCategoryCommand("MILK", dairy.id())))
                .isEqualTo(Result.failure(new AddCategoryFailure.NameTaken("MILK")));
        assertThat(service.addCategory(new AddCategoryCommand("Milk", null)).isSuccess()).isTrue();
    }

    @Test
    void addCategoryWhenParentIsNotActiveTopLevelShouldRefuse() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());
        CategoryId unknown = new CategoryId(UUID.randomUUID());

        assertThat(service.addCategory(new AddCategoryCommand("Toned Milk", milk.id())))
                .isEqualTo(Result.failure(new AddCategoryFailure.ParentIsSubcategory(milk.id())));
        assertThat(service.addCategory(new AddCategoryCommand("Toned Milk", unknown)))
                .isEqualTo(Result.failure(new AddCategoryFailure.UnknownParent(unknown)));

        deactivateCategory(dairy.id());
        assertThat(service.addCategory(new AddCategoryCommand("Curd", dairy.id())))
                .isEqualTo(Result.failure(new AddCategoryFailure.UnknownParent(dairy.id())));
    }

    @Test
    void addCategoryWhenSameNameAddedAtOnceShouldRefuseSecond() {
        addCategory("Snacks", null);
        doReturn(false).when(categories).existsByParentIdIsNullAndNameIgnoreCase(any());

        assertThat(catalogService.addCategory(new AddCategoryCommand("Snacks", null)))
                .isEqualTo(Result.failure(new AddCategoryFailure.NameTaken("Snacks")));
    }

    @Test
    void addProductShouldBeReadableBack() {
        CategoryDetails milk = addCategory("Milk", null);

        ProductDetails added = addProduct("Taaza Toned Milk", "Amul", milk.id());

        assertThat(added.mrp()).isEqualTo(rupees("29.00"));
        assertThat(added.price()).isEqualTo(rupees("27.50"));
        assertThat(added.createdAt()).isEqualTo(NOW);
        entityManager.clear();
        assertThat(service.findProduct(added.id())).contains(added);
    }

    @Test
    void addProductShouldPublishProductChangedWithCategoryNames() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());

        ProductDetails added = addProduct("Taaza Toned Milk", "Amul", milk.id());

        assertThat(events.published(ProductChanged.class)).singleElement().satisfies(event -> {
            assertThat(event.productId()).isEqualTo(added.id().value());
            assertThat(event.correlationId()).isEqualTo(added.id().value());
            assertThat(event.occurredAt()).isEqualTo(NOW);
            assertThat(event.version()).isZero();
            assertThat(event.name()).isEqualTo("Taaza Toned Milk");
            assertThat(event.brand()).isEqualTo("Amul");
            assertThat(event.packSize()).isEqualTo("500 ml");
            assertThat(event.categoryId()).isEqualTo(milk.id().value());
            assertThat(event.categoryName()).isEqualTo("Milk");
            assertThat(event.parentCategoryId()).isEqualTo(dairy.id().value());
            assertThat(event.parentCategoryName()).isEqualTo("Dairy, Bread and Eggs");
            assertThat(event.mrp()).isEqualByComparingTo(new BigDecimal("29"));
            assertThat(event.price()).isEqualByComparingTo(new BigDecimal("27.50"));
            assertThat(event.currency()).isEqualTo("INR");
            assertThat(event.maxPerOrder()).isEqualTo(5);
            assertThat(event.active()).isTrue();
            assertThat(event.topic()).isEqualTo(ProductChanged.TOPIC);
            assertThat(event.key()).isEqualTo(added.id().value().toString());
        });
    }

    @Test
    void addCategoryAndAddProductShouldWriteToAuditLog() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());
        ProductDetails added = addProduct("Taaza Toned Milk", "Amul", milk.id());

        List<AuditRecorded> audited = events.published(AuditRecorded.class);
        assertThat(audited).extracting(AuditRecorded::action)
                .containsExactly("category.added", "category.added", "product.added");
        assertThat(audited).extracting(AuditRecorded::actor).containsOnly(AuditActor.system());
        assertThat(audited).extracting(AuditRecorded::target).containsExactly(
                AuditTarget.of("category", dairy.id().value()), AuditTarget.of("category", milk.id().value()),
                AuditTarget.of("product", added.id().value()));
        assertThat(audited).extracting(AuditRecorded::details).containsExactly(
                Map.of("name", "Dairy, Bread and Eggs"),
                Map.of("name", "Milk", "parentId", dairy.id().value().toString()),
                Map.of("name", "Taaza Toned Milk", "categoryId", milk.id().value().toString()));
    }

    @Test
    void addProductWhenRefusedShouldPublishNothing() {
        CategoryDetails milk = addCategory("Milk", null);

        service.addProduct(product("Toned Milk", null, milk.id(), "29", "30"));

        assertThat(events.published(ProductChanged.class)).isEmpty();
        assertThat(events.published(AuditRecorded.class)).extracting(AuditRecorded::action)
                .containsExactly("category.added");
    }

    @Test
    void currentProductsShouldReadEveryProductInIdOrderIncludingInactive() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());
        ProductDetails toned = addProduct("Toned Milk", null, milk.id());
        ProductDetails curd = addProduct("Fresh Curd", null, dairy.id());
        ProductDetails old = addProduct("Old Milk", null, milk.id());
        jdbc.update("UPDATE catalog.products SET active = false WHERE id = ?", old.id().value());
        entityManager.clear();
        Set<UUID> ours = Set.of(toned.id().value(), curd.id().value(), old.id().value());

        List<ProductChanged> read = new ArrayList<>();
        ProductId after = null;
        while (true) {
            List<ProductChanged> page = service.currentProducts(after, 2);
            read.addAll(page);
            if (page.size() < 2) {
                break;
            }
            after = new ProductId(page.get(page.size() - 1).productId());
        }

        // Postgres orders UUIDs byte by byte, like their text; UUID.compareTo compares signed numbers instead.
        assertThat(read).extracting(event -> event.productId().toString())
                .isSortedAccordingTo(Comparator.naturalOrder());
        List<ProductChanged> found = read.stream().filter(event -> ours.contains(event.productId())).toList();
        assertThat(found).hasSize(3);
        assertThat(found).filteredOn(event -> event.productId().equals(old.id().value()))
                .singleElement().satisfies(event -> assertThat(event.active()).isFalse());
        assertThat(found).filteredOn(event -> event.productId().equals(curd.id().value()))
                .singleElement().satisfies(event -> {
                    assertThat(event.categoryName()).isEqualTo("Dairy, Bread and Eggs");
                    assertThat(event.parentCategoryId()).isNull();
                    assertThat(event.parentCategoryName()).isNull();
                });
        assertThat(found).filteredOn(event -> event.productId().equals(toned.id().value()))
                .singleElement().satisfies(event -> assertThat(event.parentCategoryName())
                        .isEqualTo("Dairy, Bread and Eggs"));
    }

    @Test
    void addProductWhenCategoryInactiveOrPriceAboveMrpShouldRefuse() {
        CategoryDetails milk = addCategory("Milk", null);
        CategoryId unknown = new CategoryId(UUID.randomUUID());

        assertThat(service.addProduct(product("Toned Milk", null, unknown, "29", "27")))
                .isEqualTo(Result.failure(new AddProductFailure.UnknownCategory(unknown)));
        assertThat(service.addProduct(product("Toned Milk", null, milk.id(), "29", "29.50")))
                .isEqualTo(Result.failure(new AddProductFailure.PriceAboveMrp(rupees("29.50"), rupees("29"))));

        deactivateCategory(milk.id());
        assertThat(service.addProduct(product("Toned Milk", null, milk.id(), "29", "27")))
                .isEqualTo(Result.failure(new AddProductFailure.UnknownCategory(milk.id())));
        assertThat(products.count()).isZero();
    }

    @Test
    void listCategoriesShouldReturnTreeSortedByName() {
        CategoryDetails snacks = addCategory("snacks", null);
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());
        CategoryDetails curd = addCategory("curd", dairy.id());
        CategoryDetails bread = addCategory("Bread", dairy.id());
        deactivateCategory(bread.id());

        assertThat(service.listCategories()).containsExactly(
                new TopCategory(dairy.id(), "Dairy, Bread and Eggs", List.of(curd, milk)),
                new TopCategory(snacks.id(), "snacks", List.of()));
    }

    @Test
    void listProductsWhenTopLevelShouldIncludeSubcategoryProducts() {
        CategoryDetails dairy = addCategory("Dairy, Bread and Eggs", null);
        CategoryDetails milk = addCategory("Milk", dairy.id());
        CategoryDetails curd = addCategory("Curd", dairy.id());
        ProductDetails toned = addProduct("Toned Milk", null, milk.id());
        ProductDetails dahi = addProduct("Dahi", null, curd.id());
        ProductDetails eggs = addProduct("Eggs", null, dairy.id());

        assertThat(ids(service.listProducts(dairy.id(), new Paging(0, 20)).orElseThrow()))
                .containsExactly(dahi.id(), eggs.id(), toned.id());
        assertThat(ids(service.listProducts(milk.id(), new Paging(0, 20)).orElseThrow()))
                .containsExactly(toned.id());
    }

    @Test
    void listProductsShouldReturnPages() {
        CategoryDetails milk = addCategory("Milk", null);
        addProduct("A Milk", null, milk.id());
        addProduct("B Milk", null, milk.id());
        ProductDetails third = addProduct("C Milk", null, milk.id());

        ProductPage first = service.listProducts(milk.id(), new Paging(0, 2)).orElseThrow();
        ProductPage second = service.listProducts(milk.id(), new Paging(1, 2)).orElseThrow();

        assertThat(first.products()).hasSize(2);
        assertThat(first.hasMore()).isTrue();
        assertThat(ids(second)).containsExactly(third.id());
        assertThat(second.hasMore()).isFalse();
        assertThat(second.page()).isEqualTo(1);
        assertThat(second.size()).isEqualTo(2);
    }

    @Test
    void listProductsWhenCategoryUnknownOrInactiveShouldReturnEmpty() {
        CategoryDetails milk = addCategory("Milk", null);
        deactivateCategory(milk.id());

        assertThat(service.listProducts(milk.id(), new Paging(0, 20))).isEmpty();
        assertThat(service.listProducts(new CategoryId(UUID.randomUUID()), new Paging(0, 20))).isEmpty();
    }

    @Test
    void searchShouldReturnSummariesInPages() {
        CategoryDetails milk = addCategory("Milk", null);
        ProductDetails amul = addProduct("Taaza Toned Milk", "Amul", milk.id());
        ProductDetails nandini = addProduct("Nandini Toned Milk", null, milk.id());

        ProductPage page = service.searchProducts("toned milk", new Paging(0, 1));

        assertThat(page.products()).hasSize(1);
        assertThat(page.hasMore()).isTrue();
        assertThat(ids(service.searchProducts("toned milk", new Paging(0, 5))))
                .containsExactlyInAnyOrder(amul.id(), nandini.id());
        assertThat(service.searchProducts("amul", new Paging(0, 5)).products()).containsExactly(
                new ProductSummary(amul.id(), "Taaza Toned Milk", "Amul", "500 ml", rupees("29"), rupees("27.50")));
        assertThat(service.searchProducts("...", new Paging(0, 5)).products()).isEmpty();
        assertThat(service.searchProducts(null, new Paging(0, 5)).products()).isEmpty();
    }

    @Test
    void findProductWhenInactiveShouldReturnEmpty() {
        CategoryDetails milk = addCategory("Milk", null);
        ProductDetails product = addProduct("Toned Milk", null, milk.id());
        jdbc.update("UPDATE catalog.products SET active = false WHERE id = ?", product.id().value());

        assertThat(service.findProduct(product.id())).isEmpty();
        assertThat(service.findProduct(new ProductId(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void findProductsShouldLeaveOutInactiveAndUnknown() {
        CategoryDetails milk = addCategory("Milk", null);
        ProductDetails toned = addProduct("Toned Milk", null, milk.id());
        ProductDetails fullCream = addProduct("Full Cream Milk", null, milk.id());
        ProductDetails doubleToned = addProduct("Double Toned Milk", null, milk.id());
        jdbc.update("UPDATE catalog.products SET active = false WHERE id = ?", doubleToned.id().value());
        entityManager.clear();

        assertThat(service.findProducts(List.of(toned.id(), fullCream.id(), doubleToned.id(),
                new ProductId(UUID.randomUUID()), toned.id()))).containsExactlyInAnyOrder(toned, fullCream);
        assertThat(service.findProducts(List.of())).isEmpty();
    }

    private CategoryDetails addCategory(String name, CategoryId parentId) {
        Result<CategoryDetails, AddCategoryFailure> result =
                service.addCategory(new AddCategoryCommand(name, parentId));
        return result.fold(category -> category, failure -> {
            throw new AssertionError("Not added: " + failure);
        });
    }

    private ProductDetails addProduct(String name, String brand, CategoryId categoryId) {
        Result<ProductDetails, AddProductFailure> result =
                service.addProduct(product(name, brand, categoryId, "29", "27.50"));
        entityManager.flush();
        return result.fold(product -> product, failure -> {
            throw new AssertionError("Not added: " + failure);
        });
    }

    private static AddProductCommand product(String name, String brand, CategoryId categoryId, String mrp,
                                             String price) {
        return new AddProductCommand(name, brand, null, "500 ml", categoryId, rupees(mrp), rupees(price), 5);
    }

    private static List<ProductId> ids(ProductPage page) {
        return page.products().stream().map(ProductSummary::id).toList();
    }

    private void deactivateCategory(CategoryId id) {
        entityManager.flush();
        jdbc.update("UPDATE catalog.categories SET active = false WHERE id = ?", id.value());
        entityManager.clear();
    }
}