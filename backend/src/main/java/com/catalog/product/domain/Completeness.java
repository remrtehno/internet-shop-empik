package com.catalog.product.domain;

import java.util.List;
import java.util.Map;

import com.catalog.category.EffectiveAttribute;
import com.catalog.category.EffectiveAttributes;

/**
 * Populated required attributes / effective required attributes. Optional attributes never count and a multivalued
 * attribute with several values counts once. A category without required attributes yields 0/0 (= complete).
 */
public record Completeness(int filled, int total) {

    public static Completeness of(EffectiveAttributes effective, Map<Long, List<AttributeValue>> values) {
        List<EffectiveAttribute> required = effective.required();
        int filled = (int) required.stream()
                .filter(a -> ProductValidator.isPopulated(values.get(a.id())))
                .count();
        return new Completeness(filled, required.size());
    }
}
