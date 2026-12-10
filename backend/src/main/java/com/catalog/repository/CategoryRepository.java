package com.catalog.repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import com.catalog.dto.CategoryResponse;
import com.catalog.model.AttributeAssignment;

/**
 * Category reads over the adjacency list. All hierarchy traversal uses recursive CTEs; the depth guard protects
 * against accidental cycles (the data model forbids them, but a runaway recursion must never take the DB down).
 */
@Repository
public class CategoryRepository {

    static final int MAX_DEPTH = 64;

    private final NamedParameterJdbcTemplate jdbc;

    public CategoryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<CategoryResponse> findAllWithPaths() {
        return jdbc.query("""
                WITH RECURSIVE tree AS (
                    SELECT id, name, parent_id, name::text AS path, 0 AS depth
                    FROM category
                    WHERE parent_id IS NULL
                    UNION ALL
                    SELECT c.id, c.name, c.parent_id, t.path || ' / ' || c.name, t.depth + 1
                    FROM category c
                    JOIN tree t ON c.parent_id = t.id
                    WHERE t.depth < :maxDepth
                )
                SELECT id, name, parent_id, path, depth FROM tree ORDER BY path, id
                """, new MapSqlParameterSource("maxDepth", MAX_DEPTH), (rs, i) -> {
            long parentId = rs.getLong("parent_id");
            return new CategoryResponse(rs.getLong("id"), rs.getString("name"), rs.wasNull() ? null : parentId,
                    rs.getString("path"), rs.getInt("depth"));
        });
    }

    public boolean exists(long id) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM category WHERE id = :id)",
                new MapSqlParameterSource("id", id), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    /** Full "Root / Child / Leaf" path for each requested category (one query for a whole page). */
    public Map<Long, String> findPaths(Collection<Long> categoryIds) {
        Map<Long, String> paths = new HashMap<>();
        if (categoryIds.isEmpty()) {
            return paths;
        }
        jdbc.query("""
                WITH RECURSIVE ancestry AS (
                    SELECT c.id AS category_id, c.parent_id, c.name, 0 AS depth
                    FROM category c
                    WHERE c.id IN (:ids)
                    UNION ALL
                    SELECT a.category_id, p.parent_id, p.name, a.depth + 1
                    FROM ancestry a
                    JOIN category p ON p.id = a.parent_id
                    WHERE a.depth < :maxDepth
                )
                SELECT category_id, string_agg(name, ' / ' ORDER BY depth DESC) AS path
                FROM ancestry
                GROUP BY category_id
                """, new MapSqlParameterSource("ids", categoryIds).addValue("maxDepth", MAX_DEPTH),
                rs -> {
                    paths.put(rs.getLong("category_id"), rs.getString("path"));
                });
        return paths;
    }

    public Optional<String> findPath(long categoryId) {
        return Optional.ofNullable(findPaths(List.of(categoryId)).get(categoryId));
    }

    /** Every attribute assignment on the ancestor path (including the category itself) of each category. */
    public List<AttributeAssignment> findAssignmentsAlongPath(Collection<Long> categoryIds) {
        if (categoryIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                WITH RECURSIVE ancestry AS (
                    SELECT c.id AS category_id, c.id AS ancestor_id, c.parent_id, 0 AS depth
                    FROM category c
                    WHERE c.id IN (:ids)
                    UNION ALL
                    SELECT a.category_id, p.id, p.parent_id, a.depth + 1
                    FROM ancestry a
                    JOIN category p ON p.id = a.parent_id
                    WHERE a.depth < :maxDepth
                )
                SELECT an.category_id, an.depth, ca.required,
                       a.id, a.code, a.name, a.type, a.multi_valued, a.dictionary_id
                FROM ancestry an
                JOIN category_attribute ca ON ca.category_id = an.ancestor_id
                JOIN attribute a ON a.id = ca.attribute_id
                ORDER BY an.category_id, an.depth, a.id
                """, new MapSqlParameterSource("ids", categoryIds).addValue("maxDepth", MAX_DEPTH),
                (rs, i) -> new AttributeAssignment(rs.getLong("category_id"), AttributeRepository.map(rs),
                        rs.getInt("depth"), rs.getBoolean("required")));
    }
}
