package com.catalog.product.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.catalog.category.CategoryService;
import com.catalog.category.EffectiveAttribute;
import com.catalog.category.EffectiveAttributes;
import com.catalog.common.error.ApiException;
import com.catalog.common.error.FieldViolation;
import com.catalog.common.error.ViolationCodes;
import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.AttributeValueParser;
import com.catalog.product.domain.EanValidator;
import com.catalog.product.domain.ProductState;
import com.catalog.product.domain.ProductValidator;
import com.catalog.product.persistence.ProductEntity;
import com.catalog.product.persistence.ProductRepository;
import com.catalog.product.web.ProductDetailsResponse;
import com.catalog.product.web.ProductRequest;
import com.catalog.product.web.ProductRequest.AttributeValuesRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional write operations for single products. The complete resulting state is validated by
 * {@link ProductValidator} before anything is flushed; a failure rolls back the whole operation.
 *
 * <p>Concurrency protocol (identical in spirit to the bulk path): the product row is locked first, the client's
 * {@code version} must equal the current version, and the flush issues a version-guarded
 * {@code UPDATE ... WHERE version = ?} as a second line of defense, so a concurrent writer makes this request fail
 * with 409 instead of overwriting.
 */
@Service
public class ProductCommandService {

    static final int MAX_NAME_LENGTH = 255;
    private static final String ATTRIBUTES = "attributes";

    private final ProductRepository products;
    private final CategoryService categories;
    private final ProductValidator validator;
    private final DictionaryMembershipLoader membershipLoader;
    private final ProductDetailsAssembler assembler;
    private final Clock clock;

    public ProductCommandService(ProductRepository products, CategoryService categories, ProductValidator validator,
                                 DictionaryMembershipLoader membershipLoader, ProductDetailsAssembler assembler,
                                 Clock clock) {
        this.products = products;
        this.categories = categories;
        this.validator = validator;
        this.membershipLoader = membershipLoader;
        this.assembler = assembler;
        this.clock = clock;
    }

    @Transactional
    public ProductDetailsResponse create(ProductRequest request) {
        ValidatedRequest valid = validate(request, false);
        if (products.existsByEan(valid.ean())) {
            throw eanConflict();
        }
        ProductEntity product = ProductEntity.create(valid.name(), valid.ean(), request.categoryId(),
                request.status(), valid.values(), now());
        products.saveAndFlush(product);
        return assembler.toDetails(product, valid.effective());
    }

    @Transactional
    public ProductDetailsResponse update(long id, ProductRequest request) {
        ProductEntity product = products.findByIdForUpdate(id)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND", "Product " + id + " does not exist"));
        if (request.version() == null) {
            throw ApiException.validation(List.of(FieldViolation.of("version", ViolationCodes.REQUIRED,
                    "version is required for updates")));
        }
        if (request.version() != product.getVersion()) {
            throw ApiException.versionConflict(request.version(), product.getVersion());
        }
        boolean categoryChanged = request.categoryId() != null && request.categoryId() != product.getCategoryId();
        ValidatedRequest valid = validate(request, categoryChanged);
        if (!valid.ean().equals(product.getEan()) && products.existsByEanAndIdNot(valid.ean(), id)) {
            throw eanConflict();
        }
        product.applyChanges(valid.name(), valid.ean(), request.categoryId(), request.status(), valid.values(), now());
        // Flush inside the method: the guarded UPDATE runs now, so the response carries the new version and a
        // concurrent modification surfaces here as an optimistic locking failure (-> 409).
        products.flush();
        return assembler.toDetails(product, valid.effective());
    }

    private record ValidatedRequest(String name, String ean, EffectiveAttributes effective,
                                    Map<Long, List<AttributeValue>> values) {
    }

    /**
     * @param dropInapplicable category change: values of attributes that do not apply to the new category are
     *                         removed instead of rejected (documented category change policy)
     */
    private ValidatedRequest validate(ProductRequest request, boolean dropInapplicable) {
        List<FieldViolation> violations = new ArrayList<>();
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty()) {
            violations.add(FieldViolation.of("name", ViolationCodes.REQUIRED, "Name is required"));
        } else if (name.length() > MAX_NAME_LENGTH) {
            violations.add(FieldViolation.of("name", ViolationCodes.INVALID_LENGTH,
                    "Name must be at most " + MAX_NAME_LENGTH + " characters"));
        }
        String ean = request.ean() == null ? "" : request.ean().strip();
        if (ean.isEmpty()) {
            violations.add(FieldViolation.of("ean", ViolationCodes.REQUIRED, "EAN is required"));
        } else if (!EanValidator.isValid(ean)) {
            violations.add(FieldViolation.of("ean", ViolationCodes.INVALID_EAN,
                    "EAN must have 8, 12, 13 or 14 digits and a valid check digit"));
        }
        if (request.status() == null) {
            violations.add(FieldViolation.of("status", ViolationCodes.REQUIRED, "Status is required"));
        }
        EffectiveAttributes effective = null;
        if (request.categoryId() == null) {
            violations.add(FieldViolation.of("categoryId", ViolationCodes.REQUIRED, "Category is required"));
        } else if (!categories.exists(request.categoryId())) {
            violations.add(FieldViolation.of("categoryId", ViolationCodes.UNKNOWN_CATEGORY,
                    "Category " + request.categoryId() + " does not exist"));
        } else {
            effective = categories.effectiveAttributes(request.categoryId());
        }

        Map<Long, List<AttributeValue>> values = Map.of();
        if (effective != null) {
            values = parseAttributes(request.attributes(), effective, dropInapplicable, violations);
            if (request.status() != null) {
                ProductState state = new ProductState(request.status(), values);
                violations.addAll(validator.validate(state, effective, membershipLoader.load(state)));
            }
        }
        if (!violations.isEmpty()) {
            throw ApiException.validation(violations);
        }
        return new ValidatedRequest(name, ean, effective, values);
    }

    private Map<Long, List<AttributeValue>> parseAttributes(List<AttributeValuesRequest> requested,
                                                            EffectiveAttributes effective, boolean dropInapplicable,
                                                            List<FieldViolation> violations) {
        Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
        if (requested == null) {
            return values;
        }
        Set<Long> seen = new HashSet<>();
        for (AttributeValuesRequest item : requested) {
            if (item == null || item.attributeId() == null) {
                violations.add(FieldViolation.of(ATTRIBUTES, ViolationCodes.REQUIRED, "attributeId is required"));
                continue;
            }
            long attributeId = item.attributeId();
            if (!seen.add(attributeId)) {
                violations.add(FieldViolation.forAttribute(ATTRIBUTES, attributeId, ViolationCodes.DUPLICATE_ATTRIBUTE,
                        "Attribute " + attributeId + " is listed more than once"));
                continue;
            }
            Optional<EffectiveAttribute> attribute = effective.get(attributeId);
            if (attribute.isEmpty()) {
                if (!dropInapplicable) {
                    violations.add(FieldViolation.forAttribute(ATTRIBUTES, attributeId,
                            ViolationCodes.ATTRIBUTE_NOT_APPLICABLE,
                            "Attribute " + attributeId + " does not apply to the selected category"));
                }
                continue;
            }
            AttributeValueParser.Result parsed = AttributeValueParser.parse(attribute.get().definition(),
                    item.values(), ATTRIBUTES);
            violations.addAll(parsed.violations());
            if (!parsed.values().isEmpty()) {
                values.put(attributeId, parsed.values());
            }
        }
        return values;
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static ApiException eanConflict() {
        return new ApiException(HttpStatus.CONFLICT, "EAN_ALREADY_EXISTS", "Conflict",
                "A product with this EAN already exists");
    }
}
