package com.binaydungdung.quickcommerce.catalog.repositories;

import com.binaydungdung.quickcommerce.catalog.models.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    /** The name of the unique index on the parent and the lower-case name. */
    String UNIQUE_NAME_CONSTRAINT = "categories_name_key";

    boolean existsByParentIdIsNullAndNameIgnoreCase(String name);

    boolean existsByParentIdAndNameIgnoreCase(UUID parentId, String name);

    Optional<Category> findByIdAndActiveTrue(UUID id);

    List<Category> findByActiveTrue();

    List<Category> findByIdIn(Collection<UUID> ids);

    /** The category and its subcategories, if they are active. Empty when the category itself is not active. */
    @Query("""
            select c.id from Category c
            where c.active = true
              and (c.id = :id or c.parentId = (select p.id from Category p where p.id = :id and p.active = true))""")
    List<UUID> findActiveIdsWithin(@Param("id") UUID id);
}