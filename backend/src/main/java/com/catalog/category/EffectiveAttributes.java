package com.catalog.category;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The resolved attribute set of one category.
 *
 * <p>Inheritance policy: a category's attributes are the union of the attributes assigned to it and to all of its
 * ancestors. An attribute assigned several times along the path is resolved once and is <b>required if any</b> of
 * those assignments is required. It counts as inherited unless it is assigned directly to the category.
 */
public final class EffectiveAttributes {

    private static final Comparator<EffectiveAttribute> ORDER = Comparator
            .comparing((EffectiveAttribute a) -> !a.required())
            .thenComparing(a -> a.definition().name())
            .thenComparingLong(EffectiveAttribute::id);

    private final long categoryId;
    private final Map<Long, EffectiveAttribute> byId;

    private EffectiveAttributes(long categoryId, Map<Long, EffectiveAttribute> byId) {
        this.categoryId = categoryId;
        this.byId = byId;
    }

    /** Merges the assignments found on the ancestor path of {@code categoryId} according to the policy above. */
    public static EffectiveAttributes resolve(long categoryId, Collection<AttributeAssignment> pathAssignments) {
        Map<Long, EffectiveAttribute> merged = new LinkedHashMap<>();
        for (AttributeAssignment a : pathAssignments) {
            if (a.categoryId() != categoryId) {
                throw new IllegalArgumentException("Assignment belongs to category " + a.categoryId());
            }
            merged.merge(a.definition().id(),
                    new EffectiveAttribute(a.definition(), a.required(), a.depth() > 0),
                    (existing, next) -> new EffectiveAttribute(existing.definition(),
                            existing.required() || next.required(),
                            existing.inherited() && next.inherited()));
        }
        Map<Long, EffectiveAttribute> ordered = new LinkedHashMap<>();
        merged.values().stream().sorted(ORDER).forEach(a -> ordered.put(a.id(), a));
        return new EffectiveAttributes(categoryId, ordered);
    }

    public long categoryId() {
        return categoryId;
    }

    public Optional<EffectiveAttribute> get(long attributeId) {
        return Optional.ofNullable(byId.get(attributeId));
    }

    public boolean contains(long attributeId) {
        return byId.containsKey(attributeId);
    }

    /** Ordered: required first, then by name. */
    public List<EffectiveAttribute> all() {
        return List.copyOf(byId.values());
    }

    public List<EffectiveAttribute> required() {
        return byId.values().stream().filter(EffectiveAttribute::required).toList();
    }
}
