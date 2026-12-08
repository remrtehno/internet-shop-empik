package com.catalog.bulk;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.catalog.attribute.AttributeDefinition;
import com.catalog.category.CategoryService;
import com.catalog.category.EffectiveAttributes;
import com.catalog.common.error.FieldViolation;
import com.catalog.common.error.ViolationCodes;
import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.DictionaryMembership;
import com.catalog.product.domain.ProductState;
import com.catalog.product.domain.ProductStatus;
import com.catalog.product.domain.ProductValidator;
import com.catalog.product.persistence.ProductValueJdbcRepository;
import com.catalog.product.persistence.ProductValueJdbcRepository.LockedProduct;
import com.catalog.product.service.DictionaryMembershipLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Processes one batch of bulk items in one explicit transaction ({@link TransactionTemplate}, no reliance on
 * {@code @Transactional} self-invocation):
 *
 * <ol>
 *   <li>lock the batch's product rows ({@code FOR UPDATE}, id order) so no manual edit can interleave;</li>
 *   <li>per product: exists? snapshot version still current? attribute applicable to the current category?
 *       complete resulting state valid (incl. the ACTIVE invariant)?</li>
 *   <li>write the new values for the valid products, bump their versions (guarded by the expected version) and
 *       persist every item outcome plus the job counters — all in the same transaction.</li>
 * </ol>
 *
 * Invalid products are detected before anything is written, so they never affect the others. If the batch fails
 * unexpectedly (e.g. a constraint violation), it is rolled back and retried product by product, each in its own
 * transaction, so one bad row cannot block the rest.
 */
@Component
class BulkBatchProcessor {

    private static final Logger log = LoggerFactory.getLogger(BulkBatchProcessor.class);
    private static final int MAX_MESSAGE_PARTS = 3;

    private final TransactionTemplate transactionTemplate;
    private final ProductValueJdbcRepository productValues;
    private final CategoryService categories;
    private final ProductValidator validator;
    private final DictionaryMembershipLoader membershipLoader;
    private final BulkJobRepository jobs;
    private final Clock clock;

    BulkBatchProcessor(TransactionTemplate transactionTemplate, ProductValueJdbcRepository productValues,
                       CategoryService categories, ProductValidator validator,
                       DictionaryMembershipLoader membershipLoader, BulkJobRepository jobs, Clock clock) {
        this.transactionTemplate = transactionTemplate;
        this.productValues = productValues;
        this.categories = categories;
        this.validator = validator;
        this.membershipLoader = membershipLoader;
        this.jobs = jobs;
        this.clock = clock;
    }

    /** Immutable per-job input shared by all batches. */
    record JobContext(long jobId, AttributeDefinition attribute, List<AttributeValue> values) {
    }

    void process(JobContext job, List<BulkJobRepository.PendingItem> items) {
        try {
            transactionTemplate.executeWithoutResult(status -> processInTransaction(job, items));
        } catch (RuntimeException e) {
            if (items.size() == 1) {
                BulkJobRepository.PendingItem item = items.getFirst();
                log.warn("Bulk job {}: product {} failed unexpectedly", job.jobId(), item.productId(), e);
                transactionTemplate.executeWithoutResult(status -> jobs.recordOutcomes(job.jobId(),
                        List.of(BulkItemOutcome.failed(item.productId(), "UNEXPECTED_ERROR",
                                "Unexpected error while updating this product")), now()));
                return;
            }
            log.warn("Bulk job {}: batch of {} failed, retrying item by item", job.jobId(), items.size(), e);
            for (BulkJobRepository.PendingItem item : items) {
                process(job, List.of(item));
            }
        }
    }

    private void processInTransaction(JobContext job, List<BulkJobRepository.PendingItem> items) {
        long attributeId = job.attribute().id();
        Map<Long, LockedProduct> locked = productValues.lockProducts(
                items.stream().map(BulkJobRepository.PendingItem::productId).toList());
        Set<Long> categoryIds = locked.values().stream().map(LockedProduct::categoryId).collect(Collectors.toSet());
        Map<Long, EffectiveAttributes> effectiveByCategory = categories.effectiveAttributes(categoryIds);

        List<BulkItemOutcome> outcomes = new ArrayList<>();
        Map<Long, LockedProduct> candidates = new LinkedHashMap<>();
        for (BulkJobRepository.PendingItem item : items) {
            LockedProduct product = locked.get(item.productId());
            if (product == null) {
                outcomes.add(BulkItemOutcome.failed(item.productId(), "PRODUCT_NOT_FOUND", "Product does not exist"));
            } else if (product.version() != item.expectedVersion()) {
                outcomes.add(BulkItemOutcome.conflict(item.productId(), "Product was modified after the job was created"
                        + " (expected version " + item.expectedVersion() + ", found " + product.version() + ")"));
            } else if (!effectiveByCategory.get(product.categoryId()).contains(attributeId)) {
                outcomes.add(BulkItemOutcome.skipped(item.productId(), ViolationCodes.ATTRIBUTE_NOT_APPLICABLE,
                        "'" + job.attribute().name() + "' does not apply to the product's category"));
            } else {
                candidates.put(item.productId(), product);
            }
        }

        Map<Long, Map<Long, List<AttributeValue>>> currentValues = productValues.loadValues(candidates.keySet());
        Map<Long, ProductState> newStates = new LinkedHashMap<>();
        candidates.forEach((id, product) -> newStates.put(id,
                new ProductState(ProductStatus.valueOf(product.status()), currentValues.getOrDefault(id, Map.of()))
                        .withReplacedValues(attributeId, job.values())));
        DictionaryMembership membership = membershipLoader.loadForValues(newStates.values().stream()
                .flatMap(s -> s.values().values().stream()).flatMap(List::stream).toList());

        Map<Long, Long> toUpdate = new LinkedHashMap<>();
        newStates.forEach((id, state) -> {
            List<FieldViolation> violations = validator.validate(state,
                    effectiveByCategory.get(candidates.get(id).categoryId()), membership);
            if (violations.isEmpty()) {
                toUpdate.put(id, candidates.get(id).version());
            } else {
                outcomes.add(BulkItemOutcome.skipped(id, skipCode(violations), summarize(violations)));
            }
        });

        Instant now = now();
        productValues.replaceAttributeValues(toUpdate.keySet(), attributeId, job.values());
        if (!toUpdate.isEmpty()) {
            List<Long> mismatched = productValues.bumpVersions(toUpdate, now);
            if (!mismatched.isEmpty()) {
                throw new IllegalStateException("Version guard failed for locked products " + mismatched);
            }
        }
        toUpdate.keySet().forEach(id -> outcomes.add(BulkItemOutcome.updated(id)));
        jobs.recordOutcomes(job.jobId(), outcomes, now);
    }

    private static String skipCode(List<FieldViolation> violations) {
        boolean onlyMissing = violations.stream()
                .allMatch(v -> ViolationCodes.REQUIRED_ATTRIBUTE_MISSING.equals(v.code()));
        return onlyMissing ? ViolationCodes.REQUIRED_ATTRIBUTE_MISSING : "VALIDATION_FAILED";
    }

    private static String summarize(List<FieldViolation> violations) {
        String joined = violations.stream().limit(MAX_MESSAGE_PARTS).map(FieldViolation::message)
                .collect(Collectors.joining("; "));
        return violations.size() > MAX_MESSAGE_PARTS ? joined + " (+" + (violations.size() - MAX_MESSAGE_PARTS) + " more)" : joined;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
