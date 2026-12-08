package com.catalog.product.web;

import java.util.List;

import com.catalog.product.domain.ProductStatus;

/**
 * Create/update request. {@code attributes} is the complete desired attribute state (PUT = full replacement).
 * {@code version} is required for updates and ignored for creation.
 */
public record ProductRequest(String name, String ean, Long categoryId, ProductStatus status, Long version,
                             List<AttributeValuesRequest> attributes) {

    /**
     * Values are kept as untyped JSON scalars here and converted by
     * {@link com.catalog.product.domain.AttributeValueParser} once the attribute type is known.
     */
    public record AttributeValuesRequest(Long attributeId, List<Object> values) {
    }
}
