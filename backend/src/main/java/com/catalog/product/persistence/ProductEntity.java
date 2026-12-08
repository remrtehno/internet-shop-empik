package com.catalog.product.persistence;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.ProductStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Write model of a product (aggregate root of its attribute values).
 *
 * <p>Versioning: JPA only increments {@code @Version} when the product row itself is dirty; changing only child rows
 * would not. {@link #applyChanges} therefore always sets {@code updatedAt}, so every successful mutation issues
 * {@code UPDATE product ... SET version = version + 1 WHERE id = ? AND version = ?}.
 */
@Entity
@Table(name = "product")
public class ProductEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 14)
    private String ean;

    @Column(nullable = false)
    private String name;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ProductStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ProductAttributeValueEntity> values = new ArrayList<>();

    protected ProductEntity() {
    }

    public static ProductEntity create(String name, String ean, long categoryId, ProductStatus status,
                                       Map<Long, List<AttributeValue>> values, Instant now) {
        ProductEntity product = new ProductEntity();
        product.createdAt = now;
        product.applyChanges(name, ean, categoryId, status, values, now);
        return product;
    }

    /** Applies the complete new state. Unchanged value rows are kept; removed ones are orphan-deleted. */
    public void applyChanges(String name, String ean, long categoryId, ProductStatus status,
                             Map<Long, List<AttributeValue>> newValues, Instant now) {
        this.name = name;
        this.ean = ean;
        this.categoryId = categoryId;
        this.status = status;
        // Strictly increasing timestamp keeps the row dirty (=> version bump) even on clock skew or a no-op change.
        this.updatedAt = updatedAt != null && !now.isAfter(updatedAt) ? updatedAt.plus(1, ChronoUnit.MICROS) : now;

        Set<ValueKey> desired = new HashSet<>();
        newValues.forEach((attributeId, list) -> list.forEach(v -> desired.add(new ValueKey(attributeId, v))));
        Set<ValueKey> kept = new HashSet<>();
        values.removeIf(row -> {
            ValueKey key = new ValueKey(row.getAttributeId(), row.toValue());
            return !desired.contains(key) || !kept.add(key);
        });
        newValues.forEach((attributeId, list) -> list.forEach(v -> {
            if (kept.add(new ValueKey(attributeId, v))) {
                values.add(new ProductAttributeValueEntity(this, attributeId, v));
            }
        }));
    }

    /** Current values grouped by attribute, in insertion order. */
    public Map<Long, List<AttributeValue>> currentValues() {
        Map<Long, List<AttributeValue>> grouped = new LinkedHashMap<>();
        for (ProductAttributeValueEntity row : values) {
            grouped.computeIfAbsent(row.getAttributeId(), k -> new ArrayList<>()).add(row.toValue());
        }
        return grouped;
    }

    private record ValueKey(long attributeId, AttributeValue value) {
    }

    public Long getId() {
        return id;
    }

    public String getEan() {
        return ean;
    }

    public String getName() {
        return name;
    }

    public long getCategoryId() {
        return categoryId;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
