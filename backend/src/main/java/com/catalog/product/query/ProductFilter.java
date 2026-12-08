package com.catalog.product.query;

import com.catalog.common.error.ApiException;
import com.catalog.product.domain.ProductStatus;

/**
 * Filter model shared by the product list and by FILTER-mode bulk selection, so both always target the same set.
 *
 * @param search            case-insensitive name substring; an all-digit term also matches EAN prefixes
 * @param categoryId        the category and all of its descendants
 * @param attributeId       dictionary attribute; must be combined with {@code dictionaryValueId}
 * @param dictionaryValueId dictionary value the product must have for {@code attributeId}
 */
public record ProductFilter(String search, Long categoryId, ProductStatus status, Long attributeId,
                            Long dictionaryValueId) {

    static final int MAX_SEARCH_LENGTH = 200;

    public ProductFilter {
        search = search == null || search.isBlank() ? null : search.strip();
    }

    public static ProductFilter none() {
        return new ProductFilter(null, null, null, null, null);
    }

    /** @throws ApiException 400 for inconsistent combinations */
    public ProductFilter validated() {
        if ((attributeId == null) != (dictionaryValueId == null)) {
            throw ApiException.badRequest("attributeId and dictionaryValueId must be provided together");
        }
        if (search != null && search.length() > MAX_SEARCH_LENGTH) {
            throw ApiException.badRequest("search must be at most " + MAX_SEARCH_LENGTH + " characters");
        }
        return this;
    }
}
