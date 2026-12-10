package com.catalog.product;

import java.util.List;
import java.util.Map;

import com.catalog.product.domain.EanValidator;
import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Product creation/editing through the REST API against PostgreSQL, focused on the ACTIVE invariant. */
class ProductApiIntegrationTest extends IntegrationTest {

    long books;
    long crime;
    long toys;
    long author;      // TEXT, multivalued, required on "Books" (inherited by Crime)
    long pages;       // NUMBER, required on Crime
    long hardcover;   // BOOLEAN, required on Crime
    long publisher;   // DICTIONARY, optional on Books
    long ageRange;    // TEXT, required on Toys
    long publishers;
    long penguin;
    long otherDictionaryValue;

    @BeforeEach
    void setUpCatalog() {
        books = catalog.category("Books", null);
        crime = catalog.category("Crime", books);
        toys = catalog.category("Toys", null);
        publishers = catalog.dictionary("Publishers");
        penguin = catalog.dictionaryValue(publishers, "Penguin");
        otherDictionaryValue = catalog.dictionaryValue(catalog.dictionary("Colors"), "Red");
        author = catalog.textAttribute("Author", true);
        pages = catalog.numberAttribute("Pages");
        hardcover = catalog.booleanAttribute("Hardcover");
        publisher = catalog.dictionaryAttribute("Publisher", publishers, false);
        ageRange = catalog.textAttribute("Age range", false);
        catalog.assign(books, author, true);
        catalog.assign(books, publisher, false);
        catalog.assign(crime, pages, true);
        catalog.assign(crime, hardcover, true);
        catalog.assign(toys, ageRange, true);
    }

    private List<Map<String, Object>> completeCrimeAttributes() {
        return List.of(attr(author, "Arthur Conan Doyle"), attr(pages, 0), attr(hardcover, false), attr(publisher, penguin));
    }

    @Test
    void createsIncompleteDraftProduct() throws Exception {
        JsonNode created = createProduct(productRequest("Sherlock Holmes", catalog.ean(), crime, "DRAFT", null,
                List.of(attr(author, "Arthur Conan Doyle"))));

        assertThat(created.get("version").asLong()).isZero();
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        assertThat(created.get("categoryPath").asText()).isEqualTo("Books / Crime");
        assertThat(created.get("completeness").get("filled").asInt()).isEqualTo(1);
        assertThat(created.get("completeness").get("total").asInt()).isEqualTo(3);
        assertThat(created.get("createdAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T.*Z");
    }

    @Test
    void createsActiveProductWhenAllRequiredAttributesArePopulatedIncludingFalseAndZero() throws Exception {
        JsonNode created = createProduct(productRequest("Hound of the Baskervilles", catalog.ean(), crime, "ACTIVE",
                null, completeCrimeAttributes()));

        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(created.get("completeness").get("filled").asInt()).isEqualTo(3);
        JsonNode attributes = created.get("attributes");
        assertThat(attributes.findValues("attributeId")).extracting(JsonNode::asLong)
                .contains(author, pages, hardcover, publisher);
        mvc.perform(get("/api/products/{id}", created.get("id").asLong()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attributes[?(@.attributeId == " + hardcover + ")].values[0]").value(hasItem(false)))
                .andExpect(jsonPath("$.attributes[?(@.attributeId == " + pages + ")].values[0]").value(hasItem(0)))
                .andExpect(jsonPath("$.attributes[?(@.attributeId == " + publisher + ")].dictionaryValues[0].value")
                        .value(hasItem("Penguin")));
    }

    @Test
    void preservesLeadingZeroesOfEan() throws Exception {
        String payload = String.format("00%010d", catalog.unique() % 10_000_000_000L);
        String ean = payload + EanValidator.checkDigit(payload);
        JsonNode created = createProduct(productRequest("Zero EAN", ean, toys, "DRAFT", null, List.of()));
        assertThat(created.get("ean").asText()).isEqualTo(ean).startsWith("00");
    }

    @Test
    void rejectsActiveProductWithMissingRequiredAttributes() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content(json(productRequest("Incomplete", catalog.ean(), crime, "ACTIVE", null,
                                List.of(attr(author, "   "), attr(pages, 100))))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[?(@.code == 'REQUIRED_ATTRIBUTE_MISSING')].attributeId")
                        .value(containsInAnyOrder((int) author, (int) hardcover)));
    }

    @Test
    void rejectsDuplicateEanWith409() throws Exception {
        String ean = catalog.ean();
        createProduct(productRequest("First", ean, toys, "DRAFT", null, List.of()));

        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content(json(productRequest("Second", ean, toys, "DRAFT", null, List.of()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EAN_ALREADY_EXISTS"));
    }

    @Test
    void rejectsInvalidDictionaryReferencesRegardlessOfStatus() throws Exception {
        for (long valueId : new long[]{otherDictionaryValue, 999_999_999L}) {
            mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                            .content(json(productRequest("Bad ref", catalog.ean(), crime, "DRAFT", null,
                                    List.of(attr(publisher, valueId))))))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.errors[0].code").value("INVALID_DICTIONARY_VALUE"))
                    .andExpect(jsonPath("$.errors[0].attributeId").value(publisher));
        }
    }

    @Test
    void rejectsWrongValueTypesCardinalityAndBasicFields() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content(json(productRequest(" ", "123", crime, "DRAFT", null,
                                List.of(attr(pages, "many"), attr(publisher, penguin, penguin + 1))))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[*].code").value(hasItems(
                        "REQUIRED", "INVALID_EAN", "INVALID_ATTRIBUTE_VALUE")));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content("{\"name\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void rejectsRemovalOfRequiredAttributeFromActiveProductAndKeepsStoredState() throws Exception {
        JsonNode created = createProduct(productRequest("Active book", catalog.ean(), crime, "ACTIVE", null,
                completeCrimeAttributes()));
        long id = created.get("id").asLong();

        putProduct(id, productRequest("Active book", created.get("ean").asText(), crime, "ACTIVE", 0L,
                List.of(attr(author, "Arthur Conan Doyle"), attr(pages, 0), attr(publisher, penguin))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("REQUIRED_ATTRIBUTE_MISSING"))
                .andExpect(jsonPath("$.errors[0].attributeId").value(hardcover));

        assertThat(version(id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM product_attribute_value WHERE product_id = ?", Long.class, id))
                .isEqualTo(4);
        assertThat(activeInvariantViolations()).isZero();
    }

    @Test
    void attributeOnlyChangeIncrementsVersionAndModificationTime() throws Exception {
        JsonNode created = createProduct(productRequest("Versioned", catalog.ean(), crime, "DRAFT", null,
                List.of(attr(author, "A"))));
        long id = created.get("id").asLong();
        String ean = created.get("ean").asText();

        JsonNode updated = body(putProduct(id, productRequest("Versioned", ean, crime, "DRAFT", 0L,
                List.of(attr(author, "A", "B"))))
                .andExpect(status().isOk()).andReturn());

        assertThat(updated.get("version").asLong()).isEqualTo(1);
        assertThat(updated.get("updatedAt").asText()).isGreaterThan(created.get("updatedAt").asText());
        assertThat(version(id)).isEqualTo(1);

        // the stale version 0 is now rejected
        putProduct(id, productRequest("Versioned", ean, crime, "DRAFT", 0L, List.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.currentVersion").value(1));
    }

    @Test
    void categoryChangeKeepsSharedValuesAndDropsInapplicableOnes() throws Exception {
        long novels = catalog.category("Novels", books);   // inherits author + publisher only
        JsonNode created = createProduct(productRequest("Moving", catalog.ean(), crime, "DRAFT", null,
                completeCrimeAttributes()));
        long id = created.get("id").asLong();

        // The client still sends the Crime-only values; the server drops what no longer applies.
        JsonNode moved = body(putProduct(id, productRequest("Moving", created.get("ean").asText(), novels, "ACTIVE", 0L,
                completeCrimeAttributes())).andExpect(status().isOk()).andReturn());

        assertThat(moved.get("categoryId").asLong()).isEqualTo(novels);
        assertThat(moved.get("attributes").findValues("attributeId")).extracting(JsonNode::asLong)
                .containsExactlyInAnyOrder(author, publisher);
        assertThat(moved.get("completeness").get("total").asInt()).isEqualTo(1);

        // Verify database state: category updated, version incremented, inapplicable attribute rows deleted.
        assertThat(jdbc.queryForObject("SELECT category_id FROM product WHERE id = ?", Long.class, id))
                .isEqualTo(novels);
        assertThat(version(id)).isEqualTo(1);
        assertThat(jdbc.queryForList(
                "SELECT attribute_id FROM product_attribute_value WHERE product_id = ?", Long.class, id))
                .containsExactlyInAnyOrder(author, publisher);
    }

    @Test
    void failedUpdateRollsBackBothProductFieldsAndAttributeValuesInDatabase() throws Exception {
        JsonNode existing = createProduct(productRequest("Existing", catalog.ean(), toys, "DRAFT", null, List.of()));
        JsonNode target = createProduct(productRequest("Original Name", catalog.ean(), crime, "ACTIVE", null,
                completeCrimeAttributes()));
        long targetId = target.get("id").asLong();
        String originalEan = target.get("ean").asText();

        // Attempt update that changes name, EAN (to a duplicate), and attribute values.
        putProduct(targetId, productRequest("Changed Name", existing.get("ean").asText(), crime, "ACTIVE", 0L,
                List.of(attr(author, "Different Author"), attr(pages, 42), attr(hardcover, true))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EAN_ALREADY_EXISTS"));

        // Verify full rollback in PostgreSQL: neither product columns nor attribute values changed.
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT name, ean, category_id, status, version FROM product WHERE id = ?", targetId);
        assertThat(row.get("name")).isEqualTo("Original Name");
        assertThat(row.get("ean")).isEqualTo(originalEan);
        assertThat(((Number) row.get("category_id")).longValue()).isEqualTo(crime);
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(((Number) row.get("version")).longValue()).isZero();
        assertThat(jdbc.queryForList(
                "SELECT text_value FROM product_attribute_value WHERE product_id = ? AND attribute_id = ?",
                String.class, targetId, author)).containsExactly("Arthur Conan Doyle");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM product_attribute_value WHERE product_id = ?", Long.class, targetId))
                .isEqualTo(4);
    }

    @Test
    void activeProductCategoryChangeIsRejectedWhenNewRequiredAttributesAreMissingUnlessSetToDraft() throws Exception {
        JsonNode created = createProduct(productRequest("Switching", catalog.ean(), crime, "ACTIVE", null,
                completeCrimeAttributes()));
        long id = created.get("id").asLong();
        String ean = created.get("ean").asText();

        putProduct(id, productRequest("Switching", ean, toys, "ACTIVE", 0L, completeCrimeAttributes()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("REQUIRED_ATTRIBUTE_MISSING"))
                .andExpect(jsonPath("$.errors[0].attributeId").value(ageRange));
        assertThat(version(id)).isZero();

        putProduct(id, productRequest("Switching", ean, toys, "DRAFT", 0L, completeCrimeAttributes()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.attributes.length()").value(0));
    }

    @Test
    void attributeOutsideCategoryIsRejectedWhenCategoryDoesNotChange() throws Exception {
        JsonNode created = createProduct(productRequest("Strict", catalog.ean(), toys, "DRAFT", null, List.of()));

        putProduct(created.get("id").asLong(), productRequest("Strict", created.get("ean").asText(), toys, "DRAFT", 0L,
                List.of(attr(pages, 10))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("ATTRIBUTE_NOT_APPLICABLE"));
    }

    @Test
    void unknownProductIs404() throws Exception {
        mvc.perform(get("/api/products/{id}", 987_654_321L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }
}
