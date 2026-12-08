package com.catalog.bulk;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.catalog.attribute.AttributeDefinition;
import com.catalog.attribute.AttributeRepository;
import com.catalog.bulk.BulkJobRequest.Selection;
import com.catalog.common.error.ApiException;
import com.catalog.common.error.FieldViolation;
import com.catalog.common.error.ViolationCodes;
import com.catalog.common.paging.PageParams;
import com.catalog.common.paging.PageResponse;
import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.AttributeValueParser;
import com.catalog.product.domain.ProductValidator;
import com.catalog.product.query.ProductFilter;
import com.catalog.product.service.DictionaryMembershipLoader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class BulkJobService {

    static final int MAX_EXPLICIT_IDS = 10_000;

    private final BulkJobRepository jobs;
    private final AttributeRepository attributes;
    private final ProductValidator validator;
    private final DictionaryMembershipLoader membershipLoader;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public BulkJobService(BulkJobRepository jobs, AttributeRepository attributes, ProductValidator validator,
                          DictionaryMembershipLoader membershipLoader, ObjectMapper objectMapper, Clock clock) {
        this.jobs = jobs;
        this.attributes = attributes;
        this.validator = validator;
        this.membershipLoader = membershipLoader;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * Validates the values once (they are identical for every product), stores the job and snapshots the target set
     * (product ids + versions) in the same transaction. Processing happens asynchronously in {@link BulkJobRunner}.
     */
    @Transactional
    public BulkJobResponse create(BulkJobRequest request) {
        List<FieldViolation> violations = new ArrayList<>();
        Selection selection = request.selection();
        if (selection == null || selection.mode() == null) {
            throw ApiException.validation(List.of(FieldViolation.of("selection", ViolationCodes.REQUIRED,
                    "selection.mode (IDS or FILTER) is required")));
        }
        if (request.attributeId() == null) {
            throw ApiException.validation(List.of(FieldViolation.of("attributeId", ViolationCodes.REQUIRED,
                    "attributeId is required")));
        }
        AttributeDefinition attribute = attributes.findById(request.attributeId())
                .orElseThrow(() -> ApiException.notFound("ATTRIBUTE_NOT_FOUND",
                        "Attribute " + request.attributeId() + " does not exist"));

        AttributeValueParser.Result parsed = AttributeValueParser.parse(attribute, request.values(), "values");
        violations.addAll(parsed.violations());
        if (parsed.isValid()) {
            violations.addAll(validator.validateValues(attribute, parsed.values(),
                    membershipLoader.loadForValues(parsed.values())));
        }

        Set<Long> ids = new LinkedHashSet<>();
        ProductFilter filter = null;
        if (selection.mode() == BulkJobRequest.SelectionMode.IDS) {
            if (selection.productIds() == null || selection.productIds().isEmpty()) {
                violations.add(FieldViolation.of("selection", ViolationCodes.REQUIRED, "productIds must not be empty"));
            } else if (selection.productIds().contains(null)) {
                violations.add(FieldViolation.of("selection", ViolationCodes.REQUIRED, "productIds must not contain null"));
            } else {
                ids.addAll(selection.productIds());
                if (ids.size() > MAX_EXPLICIT_IDS) {
                    violations.add(FieldViolation.of("selection", ViolationCodes.INVALID_LENGTH,
                            "At most " + MAX_EXPLICIT_IDS + " explicit ids; use a FILTER selection for larger sets"));
                }
            }
        } else {
            filter = (selection.filters() == null ? ProductFilter.none() : selection.filters()).validated();
        }
        if (!violations.isEmpty()) {
            throw ApiException.validation(violations);
        }

        Instant now = clock.instant();
        String valuesJson = objectMapper.writeValueAsString(parsed.values().stream().map(AttributeValue::toScalar).toList());
        String filterJson = filter == null ? null : objectMapper.writeValueAsString(filter);
        long jobId = jobs.insertJob(selection.mode().name(), filterJson, attribute.id(), valuesJson, now);
        int total = filter == null ? jobs.snapshotIds(jobId, ids) : jobs.snapshotFilter(jobId, filter);
        if (total == 0) {
            // rolls back the job row as well
            throw ApiException.validation(List.of(FieldViolation.of("selection", ViolationCodes.REQUIRED,
                    "No products match the selection")));
        }
        jobs.setTotal(jobId, total);
        return get(jobId);
    }

    @Transactional(readOnly = true)
    public BulkJobResponse get(long jobId) {
        return jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("BULK_JOB_NOT_FOUND",
                "Bulk job " + jobId + " does not exist"));
    }

    @Transactional(readOnly = true)
    public PageResponse<BulkJobItemResponse> items(long jobId, String outcome, PageParams page) {
        get(jobId);
        List<String> statuses = switch (outcome == null ? "" : outcome.toUpperCase(Locale.ROOT)) {
            case "" -> List.of();
            case "PROBLEMS" -> List.of("SKIPPED", "FAILED", "CONFLICT");
            case "PENDING", "UPDATED", "SKIPPED", "FAILED", "CONFLICT" -> List.of(outcome.toUpperCase(Locale.ROOT));
            default -> throw ApiException.badRequest(
                    "outcome must be one of PENDING, UPDATED, SKIPPED, FAILED, CONFLICT, PROBLEMS");
        };
        return jobs.findItems(jobId, statuses, page);
    }
}
