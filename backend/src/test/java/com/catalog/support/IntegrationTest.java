package com.catalog.support;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base class for integration tests against PostgreSQL (Testcontainers). Tests isolate themselves by creating their
 * own categories/attributes through {@link TestCatalog}, so no table truncation is needed between tests. The bulk
 * worker is disabled; bulk tests drive processing explicitly.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestCatalog.class})
@TestPropertySource(properties = {
        "catalog.bulk.worker-enabled=false",
        "catalog.generator.enabled=false"
})
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected TestCatalog catalog;

    @Autowired
    protected ObjectMapper objectMapper;

    protected String json(Object value) {
        return objectMapper.writeValueAsString(value);
    }

    protected JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    protected static Map<String, Object> attr(long attributeId, Object... values) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("attributeId", attributeId);
        m.put("values", Arrays.asList(values));
        return m;
    }

    protected static Map<String, Object> productRequest(String name, String ean, long categoryId, String status,
                                                        Long version, List<Map<String, Object>> attributes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("ean", ean);
        m.put("categoryId", categoryId);
        m.put("status", status);
        m.put("version", version);
        m.put("attributes", attributes);
        return m;
    }

    protected JsonNode createProduct(Map<String, Object> request) throws Exception {
        return body(mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(json(request)))
                .andExpect(status().isCreated())
                .andReturn());
    }

    protected ResultActions putProduct(long id, Map<String, Object> request) throws Exception {
        return mvc.perform(put("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json(request)));
    }

    protected long version(long productId) {
        return jdbc.queryForObject("SELECT version FROM product WHERE id = ?", Long.class, productId);
    }

    /** Number of ACTIVE products violating the required-attribute invariant (must always be 0). */
    protected long activeInvariantViolations() {
        return jdbc.queryForObject(InvariantSql.VIOLATIONS, Long.class);
    }
}
