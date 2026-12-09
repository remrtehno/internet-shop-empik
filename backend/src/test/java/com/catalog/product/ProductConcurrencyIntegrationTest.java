package com.catalog.product;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.catalog.common.error.ApiException;
import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.ProductStatus;
import com.catalog.product.persistence.ProductEntity;
import com.catalog.product.persistence.ProductRepository;
import com.catalog.product.service.ProductCommandService;
import com.catalog.product.web.ProductRequest;
import com.catalog.product.web.ProductRequest.AttributeValuesRequest;
import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real concurrent writers against PostgreSQL. Whatever the interleaving, exactly one writer per version may win;
 * the others must fail with a conflict (explicit version check or the version-guarded UPDATE).
 */
class ProductConcurrencyIntegrationTest extends IntegrationTest {

    @Autowired
    ProductCommandService commands;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    TransactionTemplate transactionTemplate;

    long category;
    long title;
    long subtitle;

    @BeforeEach
    void setUp() {
        category = catalog.category("Concurrency", null);
        title = catalog.textAttribute("Title", false);
        subtitle = catalog.textAttribute("Subtitle", false);
        catalog.assign(category, title, true);
        catalog.assign(category, subtitle, false);
    }

    @RepeatedTest(3)
    void concurrentManualUpdatesOfTheSameVersionLetExactlyOneWriterWin() throws Exception {
        long id = commands.create(request("Race", catalog.ean(), ProductStatus.DRAFT, null, "start")).id();
        String ean = jdbc.queryForObject("SELECT ean FROM product WHERE id = ?", String.class, id);

        int writers = 8;
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < writers; i++) {
            String value = "writer-" + i;
            tasks.add(() -> {
                commands.update(id, request("Race", ean, ProductStatus.DRAFT, 0L, value));
                return true;
            });
        }
        List<Outcome> outcomes = runConcurrently(tasks);

        assertThat(outcomes.stream().filter(o -> o == Outcome.SUCCESS)).hasSize(1);
        assertThat(outcomes.stream().filter(o -> o == Outcome.CONFLICT)).hasSize(writers - 1);
        assertThat(version(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM product_attribute_value WHERE product_id = ?", Long.class, id))
                .isEqualTo(1);
    }

    @Test
    void activeInvariantHoldsWhenActivationRacesWithRemovalOfARequiredValue() throws Exception {
        long id = commands.create(request("Invariant", catalog.ean(), ProductStatus.DRAFT, null, "has title")).id();
        String ean = jdbc.queryForObject("SELECT ean FROM product WHERE id = ?", String.class, id);

        // Writer A activates (valid: title present). Writer B, from the same version, removes the title (valid for
        // DRAFT). If both won, the product would be ACTIVE without its required title.
        List<Outcome> outcomes = runConcurrently(List.of(
                () -> {
                    commands.update(id, request("Invariant", ean, ProductStatus.ACTIVE, 0L, "has title"));
                    return true;
                },
                () -> {
                    commands.update(id, new ProductRequest("Invariant", ean, category, ProductStatus.DRAFT, 0L, List.of()));
                    return true;
                }));

        assertThat(outcomes).containsExactlyInAnyOrder(Outcome.SUCCESS, Outcome.CONFLICT);
        assertThat(version(id)).isEqualTo(1);
        assertThat(activeInvariantViolations()).isZero();
    }

    @Test
    void staleWriterThatAlreadyPassedTheVersionCheckIsStoppedByTheGuardedUpdate() throws Exception {
        long id = commands.create(request("Interleaved", catalog.ean(), ProductStatus.DRAFT, null, "v0")).id();
        String ean = jdbc.queryForObject("SELECT ean FROM product WHERE id = ?", String.class, id);
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch otherCommitted = new CountDownLatch(1);

        // Writer A: loads version 0 inside its transaction, then waits while writer B commits version 1.
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<Throwable> writerA = pool.submit(() -> {
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    ProductEntity product = productRepository.findWithValuesById(id).orElseThrow();
                    loaded.countDown();
                    await(otherCommitted);
                    // attribute-only change: the product row is touched only through updatedAt
                    product.applyChanges(product.getName(), product.getEan(), product.getCategoryId(),
                            product.getStatus(), Map.of(title, List.of(new AttributeValue.Text("from A"))),
                            Instant.now());
                    productRepository.flush();
                });
                return null;
            } catch (Throwable t) {
                return t;
            }
        });
        loaded.await(10, TimeUnit.SECONDS);
        commands.update(id, request("Interleaved", ean, ProductStatus.DRAFT, 0L, "from B"));
        otherCommitted.countDown();

        assertThat(writerA.get(30, TimeUnit.SECONDS)).isInstanceOf(OptimisticLockingFailureException.class);
        pool.shutdown();
        assertThat(version(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT text_value FROM product_attribute_value WHERE product_id = ?",
                String.class, id)).isEqualTo("from B");
    }

    @Test
    void manualUpdateQueuedBehindABulkBatchLockGetsAConflictWithTheCurrentVersion() throws Exception {
        long id = commands.create(new ProductRequest("Locking", catalog.ean(), category, ProductStatus.DRAFT, null,
                List.of(new AttributeValuesRequest(title, List.of("keep")),
                        new AttributeValuesRequest(subtitle, List.of("remove me"))))).id();
        String ean = jdbc.queryForObject("SELECT ean FROM product WHERE id = ?", String.class, id);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        List<Future<Throwable>> manual = new ArrayList<>();

        // Same order as BulkBatchProcessor: lock the product row, then rewrite its value rows, then bump the version.
        transactionTemplate.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT id FROM product WHERE id = ? FOR UPDATE", Long.class, id);
            manual.add(pool.submit(() -> {
                try {
                    commands.update(id, request("Locking", ean, ProductStatus.DRAFT, 0L, "keep"));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));
            sleep(500);
            jdbc.update("DELETE FROM product_attribute_value WHERE product_id = ?", id);
            jdbc.update("UPDATE product SET version = version + 1 WHERE id = ? AND version = 0", id);
        });

        assertThat(manual.getFirst().get(30, TimeUnit.SECONDS)).isInstanceOfSatisfying(ApiException.class,
                e -> {
                    assertThat(e.code()).isEqualTo("VERSION_CONFLICT");
                    assertThat(e.properties()).containsEntry("currentVersion", 1L);
                });
        pool.shutdown();
        assertThat(version(id)).isEqualTo(1);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private ProductRequest request(String name, String ean, ProductStatus status, Long version, String titleValue) {
        return new ProductRequest(name, ean, category, status, version,
                List.of(new AttributeValuesRequest(title, List.of(titleValue))));
    }

    enum Outcome { SUCCESS, CONFLICT }

    private static List<Outcome> runConcurrently(List<Callable<Boolean>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        task.call();
                        return Outcome.SUCCESS;
                    } catch (OptimisticLockingFailureException e) {
                        return Outcome.CONFLICT;
                    } catch (ApiException e) {
                        assertThat(e.code()).isEqualTo("VERSION_CONFLICT");
                        return Outcome.CONFLICT;
                    }
                }));
            }
            start.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                outcomes.add(f.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }
}
