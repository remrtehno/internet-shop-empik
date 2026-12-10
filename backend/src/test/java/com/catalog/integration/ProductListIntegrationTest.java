package com.catalog.integration;

import java.util.ArrayList;
import java.util.List;

import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Server-side filtering, sorting, pagination and completeness of the product list. */
class ProductListIntegrationTest extends IntegrationTest {

    long root;
    long child;
    long grandchild;
    long sibling;
    long genre;        // DICTIONARY, multivalued, optional on root
    long isbn;         // TEXT, required on root
    long fantasy;
    long scifi;
    String tag;

    @BeforeEach
    void setUp() {
        tag = "t" + catalog.unique();
        root = catalog.category("Root " + tag, null);
        child = catalog.category("Child", root);
        grandchild = catalog.category("Grandchild", child);
        sibling = catalog.category("Sibling " + tag, null);
        long genres = catalog.dictionary("Genres");
        fantasy = catalog.dictionaryValue(genres, "Fantasy");
        scifi = catalog.dictionaryValue(genres, "Science fiction");
        genre = catalog.dictionaryAttribute("Genre", genres, true);
        isbn = catalog.textAttribute("ISBN", false);
        catalog.assign(root, genre, false);
        catalog.assign(root, isbn, true);
        catalog.assign(grandchild, catalog.numberAttribute("Pages"), true);
    }

    @Test
    void categoryFilterIncludesAllDescendants() throws Exception {
        create("In root " + tag, root);
        create("In child " + tag, child);
        create("In grandchild " + tag, grandchild);
        create("In sibling " + tag, sibling);

        JsonNode page = list("categoryId=" + root);
        assertThat(names(page)).containsExactlyInAnyOrder("In root " + tag, "In child " + tag, "In grandchild " + tag);
        assertThat(page.get("totalElements").asLong()).isEqualTo(3);

        assertThat(names(list("categoryId=" + child))).containsExactlyInAnyOrder("In child " + tag, "In grandchild " + tag);
    }

    @Test
    void searchIsCaseInsensitivePartialOnNameAndPrefixOnEan() throws Exception {
        create("The HARRY Potter " + tag, root);
        JsonNode other = create("Other " + tag, root);

        assertThat(names(list("search=harry potter " + tag))).containsExactly("The HARRY Potter " + tag);
        assertThat(names(list("search=" + tag.toUpperCase()))).hasSize(2);
        String ean = other.get("ean").asText();
        assertThat(names(list("search=" + ean.substring(0, 12)))).contains("Other " + tag);
        // LIKE wildcards in user input are literals
        assertThat(names(list("search=%25" + tag))).isEmpty();
    }

    @Test
    void statusAndDictionaryFiltersUseExistsWithoutDuplicatingRows() throws Exception {
        long draft = create("Draft " + tag, root, attr(genre, fantasy, scifi)).get("id").asLong();
        long active = createProduct(productRequest("Active " + tag, catalog.ean(), root, "ACTIVE", null,
                List.of(attr(isbn, "978"), attr(genre, fantasy)))).get("id").asLong();
        create("No genre " + tag, root);

        JsonNode byGenre = list("categoryId=" + root + "&attributeId=" + genre + "&dictionaryValueId=" + fantasy);
        assertThat(ids(byGenre)).containsExactlyInAnyOrder(draft, active);
        assertThat(byGenre.get("totalElements").asLong()).isEqualTo(2);

        assertThat(ids(list("categoryId=" + root + "&attributeId=" + genre + "&dictionaryValueId=" + scifi)))
                .containsExactly(draft);
        assertThat(ids(list("categoryId=" + root + "&status=ACTIVE"))).containsExactly(active);
    }

    @Test
    void paginationIsDeterministicWithIdTieBreakerForEqualSortKeys() throws Exception {
        List<Long> created = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            created.add(create("Same name " + tag, sibling).get("id").asLong());
        }

        List<Long> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            JsonNode result = list("categoryId=" + sibling + "&sort=name,asc&size=3&page=" + page);
            assertThat(result.get("totalElements").asLong()).isEqualTo(7);
            assertThat(result.get("totalPages").asInt()).isEqualTo(3);
            seen.addAll(ids(result));
        }
        assertThat(seen).containsExactlyElementsOf(created);    // ascending id, no gaps, no duplicates

        List<Long> desc = ids(list("categoryId=" + sibling + "&sort=name,desc&size=100"));
        assertThat(desc).containsExactlyElementsOf(created.reversed());
    }

    @Test
    void sortsByModificationDate() throws Exception {
        long first = create("First " + tag, sibling).get("id").asLong();
        long second = create("Second " + tag, sibling).get("id").asLong();

        assertThat(ids(list("categoryId=" + sibling + "&sort=updatedAt,desc"))).containsExactly(second, first);
        assertThat(ids(list("categoryId=" + sibling + "&sort=updatedAt,asc"))).containsExactly(first, second);
    }

    @Test
    void listContainsPathAndCompletenessComputedFromInheritedRequiredAttributes() throws Exception {
        create("Complete-ish " + tag, grandchild, attr(isbn, "123"), attr(genre, fantasy));

        JsonNode item = list("categoryId=" + grandchild).get("items").get(0);
        assertThat(item.get("categoryPath").asText()).isEqualTo("Root " + tag + " / Child / Grandchild");
        assertThat(item.get("completeness").get("filled").asInt()).isEqualTo(1);
        assertThat(item.get("completeness").get("total").asInt()).isEqualTo(2);
        assertThat(item.has("attributes")).isFalse();
    }

    @Test
    void rejectsUnsupportedSortAndOutOfBoundsPaging() throws Exception {
        mvc.perform(get("/api/products?sort=ean,asc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        mvc.perform(get("/api/products?size=1000")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/products?page=-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/products?status=PUBLISHED")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/products?attributeId=1")).andExpect(status().isBadRequest());
    }

    @SafeVarargs
    private JsonNode create(String name, long categoryId, java.util.Map<String, Object>... attributes) throws Exception {
        return createProduct(productRequest(name, catalog.ean(), categoryId, "DRAFT", null, List.of(attributes)));
    }

    private JsonNode list(String query) throws Exception {
        return body(mvc.perform(get("/api/products?" + query)).andExpect(status().isOk()).andReturn());
    }

    private static List<String> names(JsonNode page) {
        List<String> names = new ArrayList<>();
        page.get("items").forEach(i -> names.add(i.get("name").asText()));
        return names;
    }

    private static List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.get("items").forEach(i -> ids.add(i.get("id").asLong()));
        return ids;
    }
}
