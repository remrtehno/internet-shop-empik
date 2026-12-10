package com.catalog.integration;

import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategoryInheritanceIntegrationTest extends IntegrationTest {

    @Test
    void resolvesInheritedAttributesAlongTheWholeAncestorPath() throws Exception {
        long root = catalog.category("Books", null);
        long child = catalog.category("Fiction", root);
        long leaf = catalog.category("Fantasy", child);
        long author = catalog.textAttribute("Author", true);
        long pages = catalog.numberAttribute("Pages");
        long series = catalog.textAttribute("Series", false);
        long hardcover = catalog.booleanAttribute("Hardcover");
        catalog.assign(root, author, true);
        catalog.assign(root, pages, false);
        catalog.assign(child, pages, true);       // redefined lower in the tree: required wins
        catalog.assign(leaf, series, false);
        catalog.assign(leaf, author, false);      // optional redefinition does not weaken "required"
        catalog.assign(child, hardcover, false);

        mvc.perform(get("/api/categories/{id}/attributes", leaf))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                // required first, then by name
                .andExpect(jsonPath("$[0].id").value(author))
                .andExpect(jsonPath("$[0].required").value(true))
                .andExpect(jsonPath("$[0].inherited").value(false))
                .andExpect(jsonPath("$[1].id").value(pages))
                .andExpect(jsonPath("$[1].required").value(true))
                .andExpect(jsonPath("$[1].inherited").value(true))
                .andExpect(jsonPath("$[2].id").value(hardcover))
                .andExpect(jsonPath("$[2].required").value(false))
                .andExpect(jsonPath("$[3].id").value(series))
                .andExpect(jsonPath("$[3].type").value("TEXT"));

        mvc.perform(get("/api/categories/{id}/attributes", root))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].id").value(pages))
                .andExpect(jsonPath("$[1].required").value(false));
    }

    @Test
    void listsCategoriesWithFullPaths() throws Exception {
        long root = catalog.category("Garden " + catalog.unique(), null);
        long child = catalog.category("Tools", root);
        long leaf = catalog.category("Shovels", child);

        mvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + leaf + ")].depth").value(hasItem(2)))
                .andExpect(jsonPath("$[?(@.id == " + leaf + ")].parentId").value(hasItem((int) child)));
    }

    @Test
    void unknownCategoryIs404WithProblemDetail() throws Exception {
        mvc.perform(get("/api/categories/{id}/attributes", 987654321L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value(404));
    }
}
