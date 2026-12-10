package com.catalog.integration;

import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AttributeIntegrationTest extends IntegrationTest {

    @Test
    void listsAllAttributesAndFiltersByTypeWithDictionaryMetadata() throws Exception {
        String tag = "t" + catalog.unique();
        long dict = catalog.dictionary("Brands " + tag);
        long textAttr = catalog.textAttribute("Author " + tag, true);
        long numAttr = catalog.numberAttribute("Pages " + tag);
        long dictAttr = catalog.dictionaryAttribute("Brand " + tag, dict, false);

        JsonNode all = body(mvc.perform(get("/api/attributes"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(all.findValues("id")).extracting(JsonNode::asLong)
                .contains(textAttr, numAttr, dictAttr);

        JsonNode dictOnly = body(mvc.perform(get("/api/attributes").param("type", "DICTIONARY"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(dictOnly.findValues("type")).extracting(JsonNode::asText)
                .containsOnly("DICTIONARY");
        JsonNode matched = null;
        for (JsonNode node : dictOnly) {
            if (node.get("id").asLong() == dictAttr) {
                matched = node;
                break;
            }
        }
        assertThat(matched).isNotNull();
        assertThat(matched.get("dictionaryId").asLong()).isEqualTo(dict);
        assertThat(matched.get("dictionaryName").asText()).startsWith("Brands " + tag);
        assertThat(matched.get("multiValued").asBoolean()).isFalse();

        JsonNode textOnly = body(mvc.perform(get("/api/attributes").param("type", "TEXT"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(textOnly.findValues("id")).extracting(JsonNode::asLong)
                .contains(textAttr)
                .doesNotContain(numAttr, dictAttr);
    }
}
