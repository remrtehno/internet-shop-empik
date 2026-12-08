package com.catalog.product.web;

import java.time.Instant;
import java.util.List;

import com.catalog.dictionary.DictionaryValueResponse;
import com.catalog.product.domain.Completeness;
import com.catalog.product.domain.ProductStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

public record ProductDetailsResponse(long id, String name, String ean, long categoryId, String categoryPath,
                                     ProductStatus status, long version, Instant createdAt, Instant updatedAt,
                                     Completeness completeness, List<AttributeValuesResponse> attributes) {

    /** {@code dictionaryValues} carries id + label for DICTIONARY attributes so clients can render selections. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AttributeValuesResponse(long attributeId, List<Object> values,
                                          List<DictionaryValueResponse> dictionaryValues) {
    }
}
