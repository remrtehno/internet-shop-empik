package com.catalog.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.catalog.service.ProductValidator;

/**
 * The complete attribute state of a product as it would be committed: status plus all values keyed by attribute id.
 * This is what {@link ProductValidator} validates, regardless of which write path produced it.
 */
public record ProductState(ProductStatus status, Map<Long, List<AttributeValue>> values) {

    public ProductState {
        Map<Long, List<AttributeValue>> copy = new LinkedHashMap<>();
        values.forEach((attributeId, list) -> copy.put(attributeId, List.copyOf(list)));
        values = Collections.unmodifiableMap(copy);
    }

    /** Returns a copy in which the values of one attribute are replaced (an empty list removes them). */
    public ProductState withReplacedValues(long attributeId, List<AttributeValue> replacement) {
        Map<Long, List<AttributeValue>> copy = new LinkedHashMap<>(values);
        if (replacement.isEmpty()) {
            copy.remove(attributeId);
        } else {
            copy.put(attributeId, replacement);
        }
        return new ProductState(status, copy);
    }
}
