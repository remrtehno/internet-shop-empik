package com.catalog.integration;

import com.catalog.service.EanValidator;
import com.catalog.support.InvariantSql;
import com.catalog.support.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.generator.CatalogDataGenerator;
import com.catalog.generator.DataGeneratorRunner;
import com.catalog.generator.DatasetProfile;

/**
 * Runs the generator at startup of a dedicated context (and therefore a dedicated PostgreSQL container), exactly as
 * Docker Compose does, then checks the generated catalog through SQL and the public API.
 */
@SpringBootTest(properties = {
        "catalog.generator.enabled=true",
        "catalog.generator.profile=small",
        "catalog.generator.mode=if-empty",
        "catalog.generator.seed=42",
        "catalog.bulk.worker-enabled=false"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DataGeneratorIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    DataGeneratorRunner runner;

    @Autowired
    CatalogDataGenerator generator;

    @Test
    void generatesSmallCatalogWithRealisticShapeAndNoInvariantViolations() {
        assertThat(count("product")).isEqualTo(5_000);
        assertThat(count("category")).isEqualTo(120);
        assertThat(count("attribute")).isEqualTo(120);
        assertThat(jdbc.queryForObject("SELECT max(c) FROM (SELECT count(*) c FROM dictionary_value "
                + "GROUP BY dictionary_id) t", Long.class)).isEqualTo(50_000);
        assertThat(jdbc.queryForObject(InvariantSql.VIOLATIONS, Long.class)).isZero();

        Integer levels = jdbc.queryForObject("""
                WITH RECURSIVE tree AS (
                    SELECT id, 1 AS level FROM category WHERE parent_id IS NULL
                    UNION ALL SELECT c.id, t.level + 1 FROM category c JOIN tree t ON c.parent_id = t.id)
                SELECT max(level) FROM tree""", Integer.class);
        assertThat(levels).isEqualTo(6);

        double valuesPerProduct = (double) count("product_attribute_value") / count("product");
        assertThat(valuesPerProduct).isBetween(10.0, 30.0);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM product WHERE status = 'DRAFT'", Long.class))
                .isBetween(1_000L, 2_000L);
        // Some drafts must be incomplete, otherwise completeness indicators would never show anything.
        assertThat(jdbc.queryForObject(InvariantSql.VIOLATIONS.replace("'ACTIVE'", "'DRAFT'"), Long.class))
                .isGreaterThan(100L);

        List<String> eans = jdbc.queryForList("SELECT ean FROM product", String.class);
        assertThat(eans).hasSize(5_000).doesNotHaveDuplicates().allMatch(EanValidator::isValid);

        assertThat(jdbc.queryForObject("SELECT count(DISTINCT category_id) FROM product", Long.class))
                .isGreaterThan(50L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM category_attribute WHERE required", Long.class))
                .isPositive();
    }

    @Test
    void generatedActiveProductsPassApplicationValidationWhenSavedUnchanged() throws Exception {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM product WHERE status = 'ACTIVE' ORDER BY id LIMIT 25", Long.class);
        for (long id : ids) {
            JsonNode details = objectMapper.readTree(mvc.perform(get("/api/products/{id}", id))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            ObjectNode request = objectMapper.createObjectNode();
            request.put("name", details.get("name").asString());
            request.put("ean", details.get("ean").asString());
            request.put("categoryId", details.get("categoryId").asLong());
            request.put("status", "ACTIVE");
            request.put("version", details.get("version").asLong());
            List<JsonNode> attributes = new ArrayList<>();
            details.get("attributes").forEach(a -> attributes.add(objectMapper.createObjectNode()
                    .put("attributeId", a.get("attributeId").asLong())
                    .set("values", a.get("values"))));
            request.putArray("attributes").addAll(attributes);

            mvc.perform(put("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void ifEmptyModeNeverTouchesAnExistingCatalogAndResetIsDeterministic() throws Exception {
        generator.truncateCatalog();
        generator.generate(DatasetProfile.SMALL, 42);
        String first = fingerprint();

        runner.run(null);
        assertThat(fingerprint()).isEqualTo(first);

        generator.truncateCatalog();
        generator.generate(DatasetProfile.SMALL, 42);
        assertThat(fingerprint()).isEqualTo(first);
    }

    private String fingerprint() {
        return jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM product_attribute_value) || ':' ||
                       (SELECT md5(string_agg(id || name || ean || status || category_id || updated_at, ',' ORDER BY id))
                        FROM product) || ':' ||
                       (SELECT md5(string_agg(product_id || '/' || attribute_id || '/'
                                   || coalesce(text_value, number_value::text, boolean_value::text,
                                               dictionary_value_id::text), ',' ORDER BY product_id, id))
                        FROM product_attribute_value)""", String.class);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
