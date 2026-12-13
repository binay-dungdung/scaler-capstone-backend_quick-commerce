package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Categories and the products in them. Categories go two levels deep: top-level categories, and subcategories under
 * them. A product belongs to one category of either level. Customers see only active categories and products.
 */
public interface CatalogService {

    Result<CategoryDetails, AddCategoryFailure> addCategory(AddCategoryCommand command);

    Result<ProductDetails, AddProductFailure> addProduct(AddProductCommand command);

    /** Every active top-level category with its active subcategories, sorted by name. */
    List<TopCategory> listCategories();

    /**
     * Active products in the category and, for a top-level category, in its subcategories, sorted by name. Empty when
     * no active category has the id.
     */
    Optional<ProductPage> listProducts(CategoryId categoryId, Paging paging);

    /**
     * Active products whose name or brand has a word starting with each word of the text, best matches first. Text
     * with no letters or digits finds nothing.
     */
    ProductPage searchProducts(String text, Paging paging);

    /** Empty when no active product has the id. */
    Optional<ProductDetails> findProduct(ProductId id);

    /** The active products among the ids, in no particular order. Ids with no active product are left out. */
    List<ProductDetails> findProducts(Collection<ProductId> ids);

    /**
     * Every product, active or not, in id order after {@code after} (from the first when null), each as the
     * {@link ProductChanged} event its last change published. For rebuilding read copies such as the search index.
     */
    List<ProductChanged> currentProducts(ProductId after, int limit);
}