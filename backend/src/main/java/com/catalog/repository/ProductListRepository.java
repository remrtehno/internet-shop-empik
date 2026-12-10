package com.catalog.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.catalog.model.PageParams;
import com.catalog.model.Completeness;
import com.catalog.model.ProductStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import com.catalog.model.ProductFilter;
import com.catalog.model.ProductSort;

/**
 * Product list reads with SQL projections. A page costs a constant number of queries regardless of page size:
 * page rows, total count, completeness for the page, category paths for the page (no N+1).
 */
@Repository
public class ProductListRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ProductListRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Row(long id, String name, String ean, long categoryId, ProductStatus status, Instant updatedAt) {
    }

    public List<Row> findPage(ProductFilter filter, ProductSort sort, PageParams page) {
        ProductFilterSql.Fragment where = ProductFilterSql.where(filter);
        MapSqlParameterSource params = where.params()
                .addValue("limit", page.size())
                .addValue("offset", page.offset());
        return jdbc.query("SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p"
                        + where.whereClause() + " ORDER BY " + sort.orderBy() + " LIMIT :limit OFFSET :offset",
                params, (rs, i) -> new Row(rs.getLong("id"), rs.getString("name"), rs.getString("ean"),
                        rs.getLong("category_id"), ProductStatus.valueOf(rs.getString("status")),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant()));
    }

    public long count(ProductFilter filter) {
        ProductFilterSql.Fragment where = ProductFilterSql.where(filter);
        Long count = jdbc.queryForObject("SELECT count(*) FROM product p" + where.whereClause(), where.params(),
                Long.class);
        return count == null ? 0 : count;
    }

    /**
     * Completeness for the given products only (computed after pagination, never for the whole catalog). Effective
     * required attributes are resolved per distinct category of the page with the same inheritance policy as
     * {@link com.catalog.model.EffectiveAttributes}: an attribute is required if any assignment on the ancestor
     * path is required, and it is counted once. A value row exists only for populated values (blank text is
     * rejected by a CHECK constraint), so EXISTS = populated, and several values count once.
     */
    public Map<Long, Completeness> completeness(Collection<Long> productIds) {
        Map<Long, Completeness> result = new HashMap<>();
        if (productIds.isEmpty()) {
            return result;
        }
        jdbc.query("""
                WITH RECURSIVE page_product AS (
                    SELECT id, category_id FROM product WHERE id IN (:ids)
                ), ancestry AS (
                    SELECT c.id AS category_id, c.id AS ancestor_id, c.parent_id, 0 AS depth
                    FROM category c
                    WHERE c.id IN (SELECT DISTINCT category_id FROM page_product)
                    UNION ALL
                    SELECT a.category_id, p.id, p.parent_id, a.depth + 1
                    FROM ancestry a
                    JOIN category p ON p.id = a.parent_id
                    WHERE a.depth < 64
                ), required_attribute AS (
                    SELECT DISTINCT a.category_id, ca.attribute_id
                    FROM ancestry a
                    JOIN category_attribute ca ON ca.category_id = a.ancestor_id
                    WHERE ca.required
                )
                SELECT pp.id,
                       count(ra.attribute_id) AS total,
                       count(ra.attribute_id) FILTER (WHERE EXISTS (
                           SELECT 1 FROM product_attribute_value v
                           WHERE v.product_id = pp.id AND v.attribute_id = ra.attribute_id)) AS filled
                FROM page_product pp
                LEFT JOIN required_attribute ra ON ra.category_id = pp.category_id
                GROUP BY pp.id
                """, new MapSqlParameterSource("ids", productIds), rs -> {
            result.put(rs.getLong("id"), new Completeness(rs.getInt("filled"), rs.getInt("total")));
        });
        return result;
    }
}
