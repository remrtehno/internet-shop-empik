package com.catalog.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import com.catalog.model.ProductFilter;

/**
 * Translates a {@link ProductFilter} into a parameterized WHERE clause over {@code product p}. User input only ever
 * travels as bind parameters; the SQL text is assembled from constant fragments.
 */
public final class ProductFilterSql {

    private ProductFilterSql() {
    }

    public record Fragment(String whereClause, MapSqlParameterSource params) {
    }

    public static Fragment where(ProductFilter filter) {
        List<String> conditions = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (filter.search() != null) {
            params.addValue("namePattern", "%" + escapeLike(filter.search()) + "%");
            if (filter.search().chars().allMatch(Character::isDigit)) {
                params.addValue("eanPrefix", filter.search() + "%");
                conditions.add("(p.name ILIKE :namePattern OR p.ean LIKE :eanPrefix)");
            } else {
                conditions.add("p.name ILIKE :namePattern");
            }
        }
        if (filter.categoryId() != null) {
            params.addValue("categoryId", filter.categoryId());
            conditions.add("""
                    p.category_id IN (
                        WITH RECURSIVE subtree AS (
                            SELECT id, 0 AS depth FROM category WHERE id = :categoryId
                            UNION ALL
                            SELECT c.id, s.depth + 1 FROM category c JOIN subtree s ON c.parent_id = s.id
                            WHERE s.depth < 64
                        )
                        SELECT id FROM subtree)""");
        }
        if (filter.status() != null) {
            params.addValue("status", filter.status().name());
            conditions.add("p.status = :status");
        }
        if (filter.attributeId() != null && filter.dictionaryValueId() != null) {
            params.addValue("filterAttributeId", filter.attributeId());
            params.addValue("filterDictionaryValueId", filter.dictionaryValueId());
            // EXISTS (not JOIN): a multivalued attribute must not duplicate product rows.
            conditions.add("""
                    EXISTS (SELECT 1 FROM product_attribute_value v
                            WHERE v.product_id = p.id
                              AND v.attribute_id = :filterAttributeId
                              AND v.dictionary_value_id = :filterDictionaryValueId)""");
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        return new Fragment(where, params);
    }

    static String escapeLike(String term) {
        return term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
