package com.binaydungdung.quickcommerce.catalog.models;

import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A group of products that customers browse, such as "Dairy, Bread and Eggs". A category without a parent is a
 * top-level category; one with a parent is a subcategory, such as "Milk". Categories go only two levels deep, so the
 * app can show them as a list of top-level categories with their subcategories.
 */
@Entity
@Table(schema = "catalog", name = "categories")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Category extends NewEntityTracking {

    public static final int MAX_NAME_LENGTH = 100;

    @Id
    private UUID id;

    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private Category(UUID id, String name, UUID parentId, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = Text.require(name, "name", MAX_NAME_LENGTH);
        this.parentId = parentId;
        this.active = true;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static Category topLevel(String name, Instant now) {
        return new Category(UUID.randomUUID(), name, null, now);
    }

    public static Category subcategoryOf(Category parent, String name, Instant now) {
        Objects.requireNonNull(parent, "parent must not be null");
        if (!parent.isTopLevel()) {
            throw new IllegalArgumentException("A subcategory cannot have subcategories: " + parent.getId());
        }
        return new Category(UUID.randomUUID(), name, parent.getId(), now);
    }

    public boolean isTopLevel() {
        return parentId == null;
    }
}