package com.catalog.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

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
}
