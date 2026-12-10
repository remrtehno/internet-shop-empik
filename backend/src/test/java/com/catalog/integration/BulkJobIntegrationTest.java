package com.catalog.integration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.catalog.exception.ApiException;
import com.catalog.model.ProductStatus;
import com.catalog.service.ProductCommandService;
import com.catalog.dto.ProductRequest;
import com.catalog.dto.ProductRequest.AttributeValuesRequest;
import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.dto.BulkJobResponse;
import com.catalog.repository.BulkJobRepository;
import com.catalog.service.BulkJobRunner;

/** Bulk jobs end to end: creation (202 + snapshot), processing by the runner, results. Worker thread disabled. */
class BulkJobIntegrationTest extends IntegrationTest {

    @Autowired
    BulkJobRunner runner;

    @Autowired
    BulkJobRepository jobRepository;

    @Autowired
    ProductCommandService commands;

    long books;
    long toys;
    long title;        // TEXT required on books
    long publisher;    // DICTIONARY single-valued, required on books
    long tags;         // TEXT multivalued optional on books
    long penguin;
    long harper;

    @BeforeEach
    void setUp() {
        books = catalog.category("Bulk books " + catalog.unique(), null);
        toys = catalog.category("Bulk toys " + catalog.unique(), null);
        long publishers = catalog.dictionary("Publishers");
        penguin = catalog.dictionaryValue(publishers, "Penguin");
        harper = catalog.dictionaryValue(publishers, "Harper");
        title = catalog.textAttribute("Title", false);
        publisher = catalog.dictionaryAttribute("Publisher", publishers, false);
        tags = catalog.textAttribute("Tags", true);
        catalog.assign(books, title, true);
        catalog.assign(books, publisher, true);
        catalog.assign(books, tags, false);
    }

    @Test
    void explicitIdsWithPartialSuccessAndClearOutcomesPerProduct() throws Exception {
        long book = book("Book", ProductStatus.ACTIVE);
        long toy = createProduct(productRequest("Toy", catalog.ean(), toys, "DRAFT", null, List.of())).get("id").asLong();
        long missing = 999_999_000L + catalog.unique() % 1000;

        JsonNode job = body(mvc.perform(post("/api/bulk-jobs").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("selection", Map.of("mode", "IDS", "productIds", List.of(book, toy, missing)),
                                "attributeId", publisher, "values", List.of(harper)))))
                .andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCount").value(3))
                .andReturn());
        long jobId = job.get("id").asLong();

        runner.runPendingJobs();

        mvc.perform(get("/api/bulk-jobs/{id}", jobId))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.processedCount").value(3))
                .andExpect(jsonPath("$.updatedCount").value(1))
                .andExpect(jsonPath("$.skippedCount").value(1))
                .andExpect(jsonPath("$.failedCount").value(1))
                .andExpect(jsonPath("$.conflictCount").value(0));
        mvc.perform(get("/api/bulk-jobs/{id}/items?outcome=PROBLEMS", jobId))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].productId").value(toy))
                .andExpect(jsonPath("$.items[0].errorCode").value("ATTRIBUTE_NOT_APPLICABLE"))
                .andExpect(jsonPath("$.items[0].productName").value("Toy"))
                .andExpect(jsonPath("$.items[1].errorCode").value("PRODUCT_NOT_FOUND"));

        assertThat(version(book)).isEqualTo(1);
        assertThat(version(toy)).isZero();
        assertThat(dictionaryValues(book, publisher)).containsExactly(harper);
    }

    @Test
    void filterSelectionIsSnapshottedBeforeProcessingEvenIfUpdatesChangeMembership() throws Exception {
        List<Long> penguinBooks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            penguinBooks.add(book("Penguin book " + i, ProductStatus.ACTIVE));
        }
        long harperBook = book("Harper book", ProductStatus.ACTIVE);
        commands.update(harperBook, request("Harper book", ean(harperBook), ProductStatus.ACTIVE, 0L, harper, List.of()));

        // Filter: books with publisher = Penguin. The job itself changes the publisher, i.e. membership.
        BulkJobResponse job = createJob(Map.of("mode", "FILTER", "filters",
                Map.of("categoryId", books, "attributeId", publisher, "dictionaryValueId", penguin)), publisher, List.of(harper));
        assertThat(job.totalCount()).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT selection_mode FROM bulk_job WHERE id = ?", String.class, job.id()))
                .isEqualTo("FILTER");

        runner.runPendingJobs();

        BulkJobResponse done = jobRepository.findById(job.id()).orElseThrow();
        assertThat(done.status()).isEqualTo("COMPLETED");
        assertThat(done.updatedCount()).isEqualTo(5);
        for (long id : penguinBooks) {
            assertThat(dictionaryValues(id, publisher)).containsExactly(harper);
            assertThat(version(id)).isEqualTo(1);
        }
        assertThat(version(harperBook)).isEqualTo(1);   // was not part of the snapshot
    }

    @Test
    void multivaluedAttributesAreReplacedAndActiveInvariantIsPreservedPerProduct() throws Exception {
        long active = book("Active", ProductStatus.ACTIVE);
        long draft = book("Draft", ProductStatus.DRAFT);
        commands.update(draft, request("Draft", ean(draft), ProductStatus.DRAFT, 0L, penguin, List.of("a", "b")));

        // 1) Replace the whole multivalued collection.
        BulkJobResponse replace = createJob(Map.of("mode", "IDS", "productIds", List.of(draft)), tags, List.of("c"));
        runner.runPendingJobs();
        assertThat(jobRepository.findById(replace.id()).orElseThrow().updatedCount()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT text_value FROM product_attribute_value WHERE product_id = ? AND attribute_id = ?",
                String.class, draft, tags)).containsExactly("c");

        // 2) Clearing a required attribute: allowed for the DRAFT, skipped for the ACTIVE product.
        BulkJobResponse clear = createJob(Map.of("mode", "IDS", "productIds", List.of(active, draft)), publisher, List.of());
        runner.runPendingJobs();

        BulkJobResponse result = jobRepository.findById(clear.id()).orElseThrow();
        assertThat(result.updatedCount()).isEqualTo(1);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(dictionaryValues(active, publisher)).containsExactly(penguin);
        assertThat(dictionaryValues(draft, publisher)).isEmpty();
        assertThat(version(active)).isZero();
        assertThat(jdbc.queryForObject("SELECT error_code FROM bulk_job_item WHERE job_id = ? AND product_id = ?",
                String.class, clear.id(), active)).isEqualTo("REQUIRED_ATTRIBUTE_MISSING");
        assertThat(activeInvariantViolations()).isZero();
    }

    @Test
    void productsModifiedAfterJobCreationAreReportedAsVersionConflicts() throws Exception {
        long untouched = book("Untouched", ProductStatus.DRAFT);
        long edited = book("Edited", ProductStatus.DRAFT);
        BulkJobResponse job = createJob(Map.of("mode", "IDS", "productIds", List.of(untouched, edited)), publisher,
                List.of(harper));

        commands.update(edited, request("Edited by a user", ean(edited), ProductStatus.DRAFT, 0L, penguin, List.of()));
        runner.runPendingJobs();

        BulkJobResponse result = jobRepository.findById(job.id()).orElseThrow();
        assertThat(result.updatedCount()).isEqualTo(1);
        assertThat(result.conflictCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM bulk_job_item WHERE job_id = ? AND product_id = ?",
                String.class, job.id(), edited)).isEqualTo("CONFLICT");
        assertThat(dictionaryValues(edited, publisher)).containsExactly(penguin);   // user's write is not overwritten
        assertThat(version(edited)).isEqualTo(1);
    }

    @Test
    void concurrentManualAndBulkWritesNeverLoseAnUpdate() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            ids.add(book("Contended " + i, ProductStatus.ACTIVE));
        }
        BulkJobResponse job = createJob(Map.of("mode", "IDS", "productIds", ids), publisher, List.of(harper));
        Map<Long, String> eans = new HashMap<>();
        ids.forEach(id -> eans.put(id, ean(id)));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<?> bulk = pool.submit(() -> runner.runPendingJobs());
        Future<List<Long>> manual = pool.submit(() -> {
            List<Long> won = new ArrayList<>();
            for (long id : ids.reversed()) {
                try {
                    commands.update(id, request("Manual", eans.get(id), ProductStatus.ACTIVE, 0L, penguin, List.of("manual")));
                    won.add(id);
                } catch (ApiException | OptimisticLockingFailureException conflict) {
                    // the bulk job got there first
                }
            }
            return won;
        });
        bulk.get(60, TimeUnit.SECONDS);
        List<Long> manualWins = manual.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        BulkJobResponse result = jobRepository.findById(job.id()).orElseThrow();
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.processedCount()).isEqualTo(60);
        assertThat(result.updatedCount() + result.conflictCount()).isEqualTo(60);
        assertThat(result.conflictCount()).isEqualTo(manualWins.size());
        for (long id : ids) {
            String itemStatus = jdbc.queryForObject("SELECT status FROM bulk_job_item WHERE job_id = ? AND product_id = ?",
                    String.class, job.id(), id);
            // exactly one writer won each product, and the stored state is the winner's
            assertThat(version(id)).isEqualTo(1);
            if (manualWins.contains(id)) {
                assertThat(itemStatus).isEqualTo("CONFLICT");
                assertThat(dictionaryValues(id, publisher)).containsExactly(penguin);
            } else {
                assertThat(itemStatus).isEqualTo("UPDATED");
                assertThat(dictionaryValues(id, publisher)).containsExactly(harper);
            }
        }
        assertThat(activeInvariantViolations()).isZero();
    }

    @Test
    void interruptedJobIsResumedFromItsRemainingPendingItems() throws Exception {
        long a = book("Resume A", ProductStatus.DRAFT);
        long b = book("Resume B", ProductStatus.DRAFT);
        BulkJobResponse job = createJob(Map.of("mode", "IDS", "productIds", List.of(a, b)), publisher, List.of(harper));
        // Simulate a crash after the job was claimed and one product was already committed.
        jdbc.update("UPDATE bulk_job SET status = 'RUNNING' WHERE id = ?", job.id());
        jdbc.update("UPDATE bulk_job_item SET status = 'UPDATED', processed_at = now() WHERE job_id = ? AND product_id = ?",
                job.id(), a);
        jdbc.update("UPDATE bulk_job SET processed_count = 1, updated_count = 1 WHERE id = ?", job.id());

        assertThat(runner.runNextJob()).isFalse();          // RUNNING jobs are not picked up twice...
        assertThat(jobRepository.requeueRunningJobs()).isEqualTo(1);   // ...until startup recovery re-queues them
        runner.runPendingJobs();

        BulkJobResponse result = jobRepository.findById(job.id()).orElseThrow();
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.processedCount()).isEqualTo(2);
        assertThat(version(a)).isZero();          // not re-processed
        assertThat(version(b)).isEqualTo(1);
    }

    @Test
    void rejectsInvalidValuesAndEmptySelectionsAtCreation() throws Exception {
        long book = book("Valid", ProductStatus.DRAFT);
        long foreignValue = catalog.dictionaryValue(catalog.dictionary("Colors"), "Blue");

        mvc.perform(post("/api/bulk-jobs").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("selection", Map.of("mode", "IDS", "productIds", List.of(book)),
                                "attributeId", publisher, "values", List.of(foreignValue)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_DICTIONARY_VALUE"));
        mvc.perform(post("/api/bulk-jobs").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("selection", Map.of("mode", "IDS", "productIds", List.of(book)),
                                "attributeId", publisher, "values", List.of(penguin, harper)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("TOO_MANY_VALUES"));
        mvc.perform(post("/api/bulk-jobs").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("selection", Map.of("mode", "FILTER", "filters", Map.of("search", "no-such-product-xyz")),
                                "attributeId", publisher, "values", List.of(penguin)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("selection"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bulk_job WHERE attribute_id = ?", Long.class, publisher))
                .isZero();
    }

    @Test
    void filterSnapshotIncludesSubcategoriesExcludesLaterProductsAndKeepsCountersConsistent() throws Exception {
        long subBooks = catalog.category("Sub books " + catalog.unique(), books);
        long parentBook = book("Match Alpha", ProductStatus.ACTIVE);
        long childBook = commands.create(new ProductRequest("Match Beta", catalog.ean(), subBooks,
                ProductStatus.ACTIVE, null, List.of(
                        new AttributeValuesRequest(title, List.of("Match Beta")),
                        new AttributeValuesRequest(publisher, List.of(penguin))))).id();
        long nonMatchingDraft = book("Match Gamma", ProductStatus.DRAFT);

        BulkJobResponse job = createJob(Map.of("mode", "FILTER", "filters",
                        Map.of("search", "Match", "categoryId", books, "status", "ACTIVE")),
                publisher, List.of(harper));
        assertThat(job.totalCount()).isEqualTo(2);

        // Product created AFTER the snapshot matches the same filter but must not be touched by the job.
        long createdAfterSnapshot = book("Match Latecomer", ProductStatus.ACTIVE);

        // Modify childBook after snapshot so the job experiences a conflict alongside a successful update.
        commands.update(childBook, new ProductRequest("Match Beta edited", ean(childBook), subBooks,
                ProductStatus.ACTIVE, 0L, List.of(
                        new AttributeValuesRequest(title, List.of("Match Beta edited")),
                        new AttributeValuesRequest(publisher, List.of(penguin)))));

        runner.runPendingJobs();

        BulkJobResponse done = jobRepository.findById(job.id()).orElseThrow();
        assertThat(done.status()).isEqualTo("COMPLETED");
        assertThat(done.processedCount()).isEqualTo(done.totalCount()).isEqualTo(2);
        assertThat(done.updatedCount() + done.skippedCount() + done.failedCount() + done.conflictCount())
                .isEqualTo(done.processedCount());
        assertThat(done.updatedCount()).isEqualTo(1);
        assertThat(done.conflictCount()).isEqualTo(1);

        // Verify DB item counts match job counters and HTTP item outcome filters return exact slices.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM bulk_job_item WHERE job_id = ? AND status = 'UPDATED'", Long.class, job.id()))
                .isEqualTo(done.updatedCount());
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM bulk_job_item WHERE job_id = ? AND status = 'CONFLICT'", Long.class, job.id()))
                .isEqualTo(done.conflictCount());

        mvc.perform(get("/api/bulk-jobs/{id}/items?outcome=UPDATED", job.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(parentBook));
        mvc.perform(get("/api/bulk-jobs/{id}/items?outcome=CONFLICT", job.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(childBook));

        assertThat(dictionaryValues(parentBook, publisher)).containsExactly(harper);
        assertThat(dictionaryValues(createdAfterSnapshot, publisher)).containsExactly(penguin);
        assertThat(version(createdAfterSnapshot)).isZero();
        assertThat(version(nonMatchingDraft)).isZero();
    }

    private long book(String name, ProductStatus status) {
        return commands.create(request(name, catalog.ean(), status, null, penguin, List.of())).id();
    }

    private ProductRequest request(String name, String ean, ProductStatus status, Long version, long publisherValue,
                                   List<String> tagValues) {
        return new ProductRequest(name, ean, books, status, version, List.of(
                new AttributeValuesRequest(title, List.of(name)),
                new AttributeValuesRequest(publisher, List.of(publisherValue)),
                new AttributeValuesRequest(tags, new ArrayList<>(tagValues))));
    }

    private BulkJobResponse createJob(Map<String, Object> selection, long attributeId, List<?> values) throws Exception {
        JsonNode body = body(mvc.perform(post("/api/bulk-jobs").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("selection", selection, "attributeId", attributeId, "values", values))))
                .andExpect(status().isAccepted()).andReturn());
        return jobRepository.findById(body.get("id").asLong()).orElseThrow();
    }

    private String ean(long productId) {
        return jdbc.queryForObject("SELECT ean FROM product WHERE id = ?", String.class, productId);
    }

    private List<Long> dictionaryValues(long productId, long attributeId) {
        return jdbc.queryForList("SELECT dictionary_value_id FROM product_attribute_value WHERE product_id = ? AND attribute_id = ?",
                Long.class, productId, attributeId);
    }
}
