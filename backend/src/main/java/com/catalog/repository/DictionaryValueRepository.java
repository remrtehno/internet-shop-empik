package com.catalog.repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import com.catalog.dto.DictionaryValueResponse;
import com.catalog.model.DictionaryValueRef;

@Repository
public class DictionaryValueRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public DictionaryValueRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean dictionaryExists(long dictionaryId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM dictionary WHERE id = :id)",
                new MapSqlParameterSource("id", dictionaryId), Boolean.class));
    }

    /**
     * Case-insensitive search. Prefix matches are ranked before other substring matches. Uses the trigram index for
     * the substring predicate and the (dictionary_id, normalized_value) unique index for unfiltered browsing.
     *
     * @param normalizedTerm already lower-cased and LIKE-escaped, or {@code null} for "no filter"
     */
    public List<DictionaryValueResponse> search(long dictionaryId, String normalizedTerm, long offset, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("dictionaryId", dictionaryId)
                .addValue("offset", offset)
                .addValue("limit", limit);
        if (normalizedTerm == null) {
            return jdbc.query("""
                    SELECT id, value FROM dictionary_value
                    WHERE dictionary_id = :dictionaryId
                    ORDER BY normalized_value, id
                    LIMIT :limit OFFSET :offset
                    """, params, (rs, i) -> new DictionaryValueResponse(rs.getLong("id"), rs.getString("value")));
        }
        params.addValue("contains", "%" + normalizedTerm + "%").addValue("prefix", normalizedTerm + "%");
        return jdbc.query("""
                SELECT id, value FROM dictionary_value
                WHERE dictionary_id = :dictionaryId AND normalized_value LIKE :contains
                ORDER BY (normalized_value LIKE :prefix) DESC, normalized_value, id
                LIMIT :limit OFFSET :offset
                """, params, (rs, i) -> new DictionaryValueResponse(rs.getLong("id"), rs.getString("value")));
    }

    public List<DictionaryValueResponse> findByIds(long dictionaryId, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query("SELECT id, value FROM dictionary_value WHERE dictionary_id = :dictionaryId AND id IN (:ids)",
                new MapSqlParameterSource("dictionaryId", dictionaryId).addValue("ids", ids),
                (rs, i) -> new DictionaryValueResponse(rs.getLong("id"), rs.getString("value")));
    }

    /**
     * Inserts the value unless an equal normalized value already exists. Safe under concurrency: the unique constraint
     * arbitrates, so concurrent callers never create duplicates and never see a constraint exception.
     *
     * @return the new id, or empty when the value already existed
     */
    public Optional<Long> insertIfAbsent(long dictionaryId, String trimmedValue) {
        return jdbc.query("""
                INSERT INTO dictionary_value (dictionary_id, value) VALUES (:dictionaryId, :value)
                ON CONFLICT ON CONSTRAINT uq_dictionary_value_normalized DO NOTHING
                RETURNING id
                """, new MapSqlParameterSource("dictionaryId", dictionaryId).addValue("value", trimmedValue),
                (rs, i) -> rs.getLong("id")).stream().findFirst();
    }

    public Optional<DictionaryValueResponse> findByNormalizedValue(long dictionaryId, String trimmedValue) {
        return jdbc.query("""
                SELECT id, value FROM dictionary_value
                WHERE dictionary_id = :dictionaryId AND normalized_value = lower(:value)
                """, new MapSqlParameterSource("dictionaryId", dictionaryId).addValue("value", trimmedValue),
                (rs, i) -> new DictionaryValueResponse(rs.getLong("id"), rs.getString("value"))).stream().findFirst();
    }

    /** Looks up values regardless of dictionary: used for membership validation and display labels. */
    public Map<Long, DictionaryValueRef> findRefs(Collection<Long> valueIds) {
        Map<Long, DictionaryValueRef> refs = new HashMap<>();
        if (valueIds.isEmpty()) {
            return refs;
        }
        jdbc.query("SELECT id, dictionary_id, value FROM dictionary_value WHERE id IN (:ids)",
                new MapSqlParameterSource("ids", valueIds), rs -> {
                    refs.put(rs.getLong("id"),
                            new DictionaryValueRef(rs.getLong("id"), rs.getLong("dictionary_id"), rs.getString("value")));
                });
        return refs;
    }
}
