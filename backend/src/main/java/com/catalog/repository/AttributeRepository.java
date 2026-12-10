package com.catalog.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import com.catalog.dto.AttributeResponse;
import com.catalog.model.AttributeDefinition;
import com.catalog.model.AttributeType;

@Repository
public class AttributeRepository {

    private static final String SELECT = """
            SELECT a.id, a.code, a.name, a.type, a.multi_valued, a.dictionary_id, d.name AS dictionary_name
            FROM attribute a
            LEFT JOIN dictionary d ON d.id = a.dictionary_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AttributeRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<AttributeResponse> findAll(AttributeType type) {
        if (type == null) {
            return jdbc.query(SELECT + " ORDER BY a.name, a.id", (rs, i) -> toResponse(rs));
        }
        return jdbc.query(SELECT + " WHERE a.type = :type ORDER BY a.name, a.id",
                new MapSqlParameterSource("type", type.name()), (rs, i) -> toResponse(rs));
    }

    public Optional<AttributeDefinition> findById(long id) {
        return jdbc.query(SELECT + " WHERE a.id = :id", new MapSqlParameterSource("id", id), (rs, i) -> map(rs))
                .stream().findFirst();
    }

    public static AttributeDefinition map(ResultSet rs) throws SQLException {
        long dictionaryId = rs.getLong("dictionary_id");
        return new AttributeDefinition(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                AttributeType.valueOf(rs.getString("type")),
                rs.getBoolean("multi_valued"),
                rs.wasNull() ? null : dictionaryId);
    }

    private static AttributeResponse toResponse(ResultSet rs) throws SQLException {
        AttributeDefinition d = map(rs);
        return new AttributeResponse(d.id(), d.code(), d.name(), d.type(), d.multiValued(), d.dictionaryId(),
                rs.getString("dictionary_name"));
    }
}
