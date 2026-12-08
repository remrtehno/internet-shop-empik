package com.catalog.product.web;

import java.time.Instant;

import com.catalog.product.domain.Completeness;
import com.catalog.product.domain.ProductStatus;

/** Only what the product table needs. */
public record ProductListItem(long id, String name, String ean, long categoryId, String categoryPath,
                              ProductStatus status, Completeness completeness, Instant updatedAt) {
}
