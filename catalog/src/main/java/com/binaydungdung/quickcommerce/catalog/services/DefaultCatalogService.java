package com.binaydungdung.quickcommerce.catalog.services;

import com.binaydungdung.quickcommerce.catalog.api.AddCategoryCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddCategoryFailure;
import com.binaydungdung.quickcommerce.catalog.api.AddProductCommand;
import com.binaydungdung.quickcommerce.catalog.api.AddProductFailure;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.CategoryDetails;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.catalog.api.ProductPage;
import com.binaydungdung.quickcommerce.catalog.api.ProductSummary;
import com.binaydungdung.quickcommerce.catalog.api.TopCategory;
import com.binaydungdung.quickcommerce.catalog.models.Category;
import com.binaydungdung.quickcommerce.catalog.models.Product;
import com.binaydungdung.quickcommerce.catalog.repositories.CategoryRepository;
import com.binaydungdung.quickcommerce.catalog.repositories.ProductRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Category names are checked before saving so the usual duplicate gets a clear answer, and the unique index catches
 * two admins adding the same name at the same moment. Lists are sorted by name ignoring letter case, then by id, so a
 * page never shows a product twice or skips one while nothing changes. Every change to a product publishes
 * {@link ProductChanged} in the same transaction.
 */
@Service
@Transactional(readOnly = true)
public class DefaultCatalogService implements CatalogService {

    private static final Logger log = LoggerFactory.getLogger(DefaultCatalogService.class);
    private static final Comparator<Category> BY_NAME =
            Comparator.comparing((Category category) -> category.getName().toLowerCase(Locale.ROOT))
                    .thenComparing(Category::getId);

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final DomainEventPublisher events;
    private final Clock clock;

    public DefaultCatalogService(CategoryRepository categories, ProductRepository products,
                                 DomainEventPublisher events, Clock clock) {
        this.categories = categories;
        this.products = products;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Result<CategoryDetails, AddCategoryFailure> addCategory(AddCategoryCommand command) {
        String name = command.name() == null ? null : command.name().strip();
        Category category;
        if (command.parentId() == null) {
            if (categories.existsByParentIdIsNullAndNameIgnoreCase(name)) {
                return Result.failure(new AddCategoryFailure.NameTaken(name));
            }
            category = Category.topLevel(name, clock.instant());
        } else {
            Optional<Category> parent = categories.findByIdAndActiveTrue(command.parentId().value());
            if (parent.isEmpty()) {
                return Result.failure(new AddCategoryFailure.UnknownParent(command.parentId()));
            }
            if (!parent.get().isTopLevel()) {
                return Result.failure(new AddCategoryFailure.ParentIsSubcategory(command.parentId()));
            }
            if (categories.existsByParentIdAndNameIgnoreCase(parent.get().getId(), name)) {
                return Result.failure(new AddCategoryFailure.NameTaken(name));
            }
            category = Category.subcategoryOf(parent.get(), name, clock.instant());
        }
        try {
            categories.saveAndFlush(category);
        } catch (DataIntegrityViolationException e) {
            if (!isDuplicateName(e)) {
                throw e;
            }
            rollBackCurrentTransaction();
            return Result.failure(new AddCategoryFailure.NameTaken(name));
        }
        log.info("Added category {}", category.getId());
        Map<String, String> details = new HashMap<>();
        details.put("name", category.getName());
        details.put("parentId", category.getParentId() == null ? null : category.getParentId().toString());
        events.publish(AuditRecorded.of("category.added", AuditTarget.of("category", category.getId()), details,
                category.getCreatedAt()));
        return Result.success(details(category));
    }

    @Override
    @Transactional
    public Result<ProductDetails, AddProductFailure> addProduct(AddProductCommand command) {
        Optional<Category> category = categories.findByIdAndActiveTrue(command.categoryId().value());
        if (category.isEmpty()) {
            return Result.failure(new AddProductFailure.UnknownCategory(command.categoryId()));
        }
        if (Product.isAboveMrp(command.price(), command.mrp())) {
            return Result.failure(new AddProductFailure.PriceAboveMrp(command.price(), command.mrp()));
        }
        Product product = Product.create(command.name(), command.brand(), command.description(), command.packSize(),
                category.get(), command.mrp(), command.price(), command.maxPerOrder(), clock.instant());
        products.save(product);
        events.publish(changed(product, category.get(), parentOf(category.get())));
        events.publish(AuditRecorded.of("product.added", AuditTarget.of("product", product.getId()),
                Map.of("name", product.getName(), "categoryId", product.getCategoryId().toString()),
                product.getCreatedAt()));
        log.info("Added product {} to category {}", product.getId(), product.getCategoryId());
        return Result.success(details(product));
    }

    @Override
    public List<TopCategory> listCategories() {
        List<Category> active = categories.findByActiveTrue();
        Map<UUID, List<Category>> subcategories = active.stream()
                .filter(category -> !category.isTopLevel())
                .collect(Collectors.groupingBy(Category::getParentId));
        return active.stream()
                .filter(Category::isTopLevel)
                .sorted(BY_NAME)
                .map(top -> new TopCategory(new CategoryId(top.getId()), top.getName(),
                        subcategories.getOrDefault(top.getId(), List.of()).stream()
                                .sorted(BY_NAME)
                                .map(DefaultCatalogService::details)
                                .toList()))
                .toList();
    }

    @Override
    public Optional<ProductPage> listProducts(CategoryId categoryId, Paging paging) {
        List<UUID> categoryIds = categories.findActiveIdsWithin(categoryId.value());
        if (categoryIds.isEmpty()) {
            return Optional.empty();
        }
        Slice<Product> slice = products.findActiveInCategories(categoryIds,
                PageRequest.of(paging.page(), paging.size()));
        return Optional.of(new ProductPage(slice.map(DefaultCatalogService::summary).getContent(), paging.page(),
                paging.size(), slice.hasNext()));
    }

    @Override
    public ProductPage searchProducts(String text, Paging paging) {
        List<Product> found = products.searchActive(text == null ? "" : text, paging.offset(), paging.size() + 1);
        boolean hasMore = found.size() > paging.size();
        List<ProductSummary> page = found.stream().limit(paging.size()).map(DefaultCatalogService::summary).toList();
        return new ProductPage(page, paging.page(), paging.size(), hasMore);
    }

    @Override
    public Optional<ProductDetails> findProduct(ProductId id) {
        return products.findByIdAndActiveTrue(id.value()).map(DefaultCatalogService::details);
    }

    @Override
    public List<ProductDetails> findProducts(Collection<ProductId> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return products.findByIdInAndActiveTrue(ids.stream().map(ProductId::value).distinct().toList()).stream()
                .map(DefaultCatalogService::details)
                .toList();
    }

    @Override
    public List<ProductChanged> currentProducts(ProductId after, int limit) {
        List<Product> page = products.findAfter(after == null ? null : after.value(), PageRequest.of(0, limit));
        Set<UUID> categoryIds = page.stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Map<UUID, Category> byId = new HashMap<>();
        categories.findByIdIn(categoryIds).forEach(category -> byId.put(category.getId(), category));
        Set<UUID> parentIds = byId.values().stream()
                .map(Category::getParentId)
                .filter(Objects::nonNull)
                .filter(id -> !byId.containsKey(id))
                .collect(Collectors.toSet());
        if (!parentIds.isEmpty()) {
            categories.findByIdIn(parentIds).forEach(category -> byId.put(category.getId(), category));
        }
        return page.stream()
                .map(product -> {
                    Category category = byId.get(product.getCategoryId());
                    return changed(product, category,
                            category.getParentId() == null ? null : byId.get(category.getParentId()));
                })
                .toList();
    }

    private Category parentOf(Category category) {
        return category.isTopLevel() ? null : categories.findById(category.getParentId()).orElseThrow();
    }

    private ProductChanged changed(Product product, Category category, Category parent) {
        return new ProductChanged(UUID.randomUUID(), clock.instant(), product.getId(), Optional.empty(),
                product.getId(), product.getVersion(), product.getName(), product.getBrand(),
                product.getDescription(), product.getPackSize(), category.getId(), category.getName(),
                parent == null ? null : parent.getId(), parent == null ? null : parent.getName(),
                product.mrp().amount(), product.price().amount(), product.mrp().currency().getCurrencyCode(),
                product.getMaxPerOrder(), product.isActive(), product.getCreatedAt());
    }

    private static boolean isDuplicateName(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation
                && CategoryRepository.UNIQUE_NAME_CONSTRAINT.equals(violation.getConstraintName());
    }

    /**
     * The failed insert has already marked the transaction for rollback. Marking it here as well makes the commit
     * roll back quietly instead of throwing UnexpectedRollbackException, so the caller still gets NameTaken.
     */
    private static void rollBackCurrentTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }

    private static CategoryDetails details(Category category) {
        return new CategoryDetails(new CategoryId(category.getId()), category.getName(),
                category.getParentId() == null ? null : new CategoryId(category.getParentId()));
    }

    private static ProductDetails details(Product product) {
        return new ProductDetails(new ProductId(product.getId()), product.getName(), product.getBrand(),
                product.getDescription(), product.getPackSize(), new CategoryId(product.getCategoryId()),
                product.mrp(), product.price(), product.getMaxPerOrder(), product.getCreatedAt());
    }

    private static ProductSummary summary(Product product) {
        return new ProductSummary(new ProductId(product.getId()), product.getName(), product.getBrand(),
                product.getPackSize(), product.mrp(), product.price());
    }
}