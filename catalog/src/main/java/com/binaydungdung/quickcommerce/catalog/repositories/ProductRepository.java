package com.binaydungdung.quickcommerce.catalog.repositories;

import com.binaydungdung.quickcommerce.catalog.models.Product;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    int MAX_SEARCH_WORDS = 8;

    Optional<Product> findByIdAndActiveTrue(UUID id);

    /** Every product, active or not, in id order after {@code afterId}; a null afterId starts at the first. */
    @Query("""
            select p from Product p
            where :afterId is null or p.id > :afterId
            order by p.id""")
    List<Product> findAfter(@Param("afterId") UUID afterId, Pageable pageable);

    List<Product> findByIdInAndActiveTrue(Collection<UUID> ids);

    /** A slice reads one row more than the page size to know whether there is a next page, and never counts. */
    @Query("""
            select p from Product p
            where p.active = true and p.categoryId in :categoryIds
            order by lower(p.name), p.id""")
    Slice<Product> findActiveInCategories(@Param("categoryIds") Collection<UUID> categoryIds, Pageable pageable);

    /**
     * Active products whose name or brand has a word starting with each word of the text, best matches first. Only
     * letters and digits are kept from the text, so it can never change the shape of the search query. Text with no
     * letters or digits finds nothing.
     */
    default List<Product> searchActive(String text, int offset, int limit) {
        String words = Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+"))
                .filter(word -> !word.isEmpty())
                .distinct()
                .limit(MAX_SEARCH_WORDS)
                .map(word -> word + ":*")
                .collect(Collectors.joining(" & "));
        return words.isEmpty() ? List.of() : findActiveMatching(words, offset, limit);
    }

    /** {@code query} is a Postgres text search query such as {@code amul:* & milk:*}. */
    @Query(nativeQuery = true, value = """
            SELECT p.* FROM catalog.products p
            WHERE p.active AND p.search_words @@ to_tsquery('simple', :query)
            ORDER BY ts_rank(p.search_words, to_tsquery('simple', :query)) DESC, lower(p.name), p.id
            OFFSET :offset LIMIT :limit""")
    List<Product> findActiveMatching(@Param("query") String query, @Param("offset") int offset,
                                     @Param("limit") int limit);
}