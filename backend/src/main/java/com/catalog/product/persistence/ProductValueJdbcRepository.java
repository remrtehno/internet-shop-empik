package com.catalog.product.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.catalog.product.domain.AttributeValue;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Set-based JDBC access to products and their values for batch write paths (bulk jobs). Must be called inside a
 * transaction that holds the product row locks.
 */
@Repository
public class ProductValueJdbcRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ProductValueJdbcRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record LockedProduct(long id, long categoryId, String status, long version) {
    }

    /** Locks the rows in id order (consistent lock ordering avoids deadlocks between batches). */
    public Map<Long, LockedProduct> lockProducts(Collection<Long> productIds) {
        Map<Long, LockedProduct> rows = new HashMap<>();
        jdbc.query("""
                SELECT id, category_id, status, version FROM product
                WHERE id IN (:ids)
                ORDER BY id
                FOR UPDATE
                """, new MapSqlParameterSource("ids", productIds), rs -> {
            rows.put(rs.getLong("id"), new LockedProduct(rs.getLong("id"), rs.getLong("category_id"),
                    rs.getString("status"), rs.getLong("version")));
        });
        return rows;
    }

    public Map<Long, Map<Long, List<AttributeValue>>> loadValues(Collection<Long> productIds) {
        Map<Long, Map<Long, List<AttributeValue>>> result = new HashMap<>();
        if (productIds.isEmpty()) {
            return result;
        }
        jdbc.query("""
                SELECT product_id, attribute_id, text_value, number_value, boolean_value, dictionary_value_id
                FROM product_attribute_value
                WHERE product_id IN (:ids)
                ORDER BY product_id, attribute_id, id
                """, new MapSqlParameterSource("ids", productIds), rs -> {
            result.computeIfAbsent(rs.getLong("product_id"), k -> new LinkedHashMap<>())
                    .computeIfAbsent(rs.getLong("attribute_id"), k -> new ArrayList<>())
                    .add(mapValue(rs));
        });
        return result;
    }

    /** Replaces the whole value collection of one attribute for the given products. */
    public void replaceAttributeValues(Collection<Long> productIds, long attributeId, List<AttributeValue> values) {
        if (productIds.isEmpty()) {
            return;
        }
        jdbc.update("DELETE FROM product_attribute_value WHERE attribute_id = :attributeId AND product_id IN (:ids)",
                new MapSqlParameterSource("attributeId", attributeId).addValue("ids", productIds));
        if (values.isEmpty()) {
            return;
        }
        List<SqlParameterSource> rows = new ArrayList<>(productIds.size() * values.size());
        for (Long productId : productIds) {
            for (AttributeValue value : values) {
                rows.add(valueParams(productId, attributeId, value));
            }
        }
        jdbc.batchUpdate("""
                INSERT INTO product_attribute_value
                    (product_id, attribute_id, text_value, number_value, boolean_value, dictionary_value_id)
                VALUES (:productId, :attributeId, :text, :number, :bool, :dictionaryValueId)
                """, rows.toArray(SqlParameterSource[]::new));
    }

    /**
     * Version-guarded bump for products whose rows are already locked by this transaction.
     *
     * @return ids whose guarded update did not match (must not happen while the lock is held)
     */
    public List<Long> bumpVersions(Map<Long, Long> expectedVersionById, Instant now) {
        List<Long> ids = new ArrayList<>(expectedVersionById.keySet());
        SqlParameterSource[] params = ids.stream()
                .map(id -> new MapSqlParameterSource("id", id)
                        .addValue("expected", expectedVersionById.get(id))
                        .addValue("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC)))
                .toArray(SqlParameterSource[]::new);
        int[] counts = jdbc.batchUpdate("""
                UPDATE product
                SET version = version + 1,
                    updated_at = GREATEST(:now, updated_at + INTERVAL '1 microsecond')
                WHERE id = :id AND version = :expected
                """, params);
        List<Long> mismatched = new ArrayList<>();
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] != 1) {
                mismatched.add(ids.get(i));
            }
        }
        return mismatched;
    }

    private static MapSqlParameterSource valueParams(long productId, long attributeId, AttributeValue value) {
        MapSqlParameterSource p = new MapSqlParameterSource("productId", productId)
                .addValue("attributeId", attributeId)
                .addValue("text", null, Types.VARCHAR)
                .addValue("number", null, Types.NUMERIC)
                .addValue("bool", null, Types.BOOLEAN)
                .addValue("dictionaryValueId", null, Types.BIGINT);
        switch (value) {
            case AttributeValue.Text t -> p.addValue("text", t.value(), Types.VARCHAR);
            case AttributeValue.Number n -> p.addValue("number", n.value(), Types.NUMERIC);
            case AttributeValue.Bool b -> p.addValue("bool", b.value(), Types.BOOLEAN);
            case AttributeValue.DictionaryRef r -> p.addValue("dictionaryValueId", r.valueId(), Types.BIGINT);
        }
        return p;
    }

    static AttributeValue mapValue(ResultSet rs) throws SQLException {
        String text = rs.getString("text_value");
        if (text != null) {
            return new AttributeValue.Text(text);
        }
        BigDecimal number = rs.getBigDecimal("number_value");
        if (number != null) {
            return new AttributeValue.Number(number);
        }
        boolean bool = rs.getBoolean("boolean_value");
        if (!rs.wasNull()) {
            return new AttributeValue.Bool(bool);
        }
        return new AttributeValue.DictionaryRef(rs.getLong("dictionary_value_id"));
    }
}
