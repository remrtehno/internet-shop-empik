package com.catalog.bulk;

import com.catalog.attribute.AttributeDefinition;
import com.catalog.attribute.AttributeType;
import com.catalog.category.AttributeAssignment;
import com.catalog.category.CategoryService;
import com.catalog.category.EffectiveAttributes;
import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.ProductValidator;
import com.catalog.product.persistence.ProductValueJdbcRepository;
import com.catalog.product.service.DictionaryMembershipLoader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The fallback path cannot be triggered through the API without corrupting data, so it is tested with mocks: an
 * unexpected failure must roll the batch back and isolate the faulty product instead of failing the whole batch.
 */
class BulkBatchProcessorTest {

    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final ProductValueJdbcRepository productValues = mock(ProductValueJdbcRepository.class);
    private final CategoryService categories = mock(CategoryService.class);
    private final BulkJobRepository jobs = mock(BulkJobRepository.class);

    private final BulkBatchProcessor processor = new BulkBatchProcessor(new TransactionTemplate(transactionManager),
            productValues, categories, new ProductValidator(), mock(DictionaryMembershipLoader.class), jobs,
            Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC));

    private final BulkBatchProcessor.JobContext job = new BulkBatchProcessor.JobContext(7,
            new AttributeDefinition(3, "color", "Color", AttributeType.TEXT, false, null),
            List.of(new AttributeValue.Text("Red")));

    @Test
    void unexpectedBatchFailureIsRolledBackAndRetriedProductByProduct() {
        // Product 1 breaks every transaction it is part of; product 2 no longer exists.
        when(productValues.lockProducts(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            if (ids.contains(1L)) {
                throw new IllegalStateException("simulated database failure");
            }
            return Map.of();
        });
        when(categories.effectiveAttributes(anyCollection())).thenReturn(Map.of());

        processor.process(job, List.of(new BulkJobRepository.PendingItem(1, 0),
                new BulkJobRepository.PendingItem(2, 0)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BulkItemOutcome>> recorded = ArgumentCaptor.forClass(List.class);
        verify(jobs, times(2)).recordOutcomes(eq(7L), recorded.capture(), any(Instant.class));
        List<BulkItemOutcome> outcomes = new ArrayList<>();
        recorded.getAllValues().forEach(outcomes::addAll);
        assertThat(outcomes).containsExactlyInAnyOrder(
                BulkItemOutcome.failed(2, "PRODUCT_NOT_FOUND", "Product does not exist"),
                BulkItemOutcome.failed(1, "UNEXPECTED_ERROR", "Unexpected error while updating this product"));

        // Whole batch and the single retry of product 1 were rolled back; nothing was written for them.
        verify(transactionManager, times(2)).rollback(any());
        verify(productValues, times(0)).bumpVersions(any(), any());
    }

    @Test
    void validBatchWritesValuesBumpsVersionsAndRecordsOutcomesInOneTransaction() {
        when(productValues.lockProducts(anyCollection())).thenReturn(Map.of(
                1L, new ProductValueJdbcRepository.LockedProduct(1, 10, "DRAFT", 4)));
        when(categories.effectiveAttributes(anyCollection())).thenAnswer(invocation -> Map.of(10L,
                EffectiveAttributes.resolve(10, List.of(new AttributeAssignment(10, job.attribute(), 0, false)))));
        when(productValues.bumpVersions(any(), any())).thenReturn(List.of());

        processor.process(job, List.of(new BulkJobRepository.PendingItem(1, 4)));

        verify(productValues).replaceAttributeValues(eq(Set.of(1L)), eq(3L), eq(job.values()));
        verify(productValues).bumpVersions(eq(Map.of(1L, 4L)), any(Instant.class));
        verify(jobs).recordOutcomes(anyLong(), eq(List.of(BulkItemOutcome.updated(1))), any(Instant.class));
        verify(transactionManager, times(1)).commit(any());
        verify(transactionManager, times(0)).rollback(any());
    }
}
