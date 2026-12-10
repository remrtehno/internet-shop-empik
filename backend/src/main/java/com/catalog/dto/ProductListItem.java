package com.catalog.dto;

import java.time.Instant;

import com.catalog.model.Completeness;
import com.catalog.model.ProductStatus;

/** Only what the product table needs. */
public record ProductListItem(long id, String name, String ean, long categoryId, String categoryPath,
                              ProductStatus status, Completeness completeness, Instant updatedAt) {
}
