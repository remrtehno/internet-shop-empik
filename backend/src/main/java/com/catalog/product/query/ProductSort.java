package com.catalog.product.query;

import com.catalog.common.error.ApiException;

/** Allowlisted sort orders. The id tie-breaker makes pagination deterministic. */
public enum ProductSort {
    NAME_ASC("name,asc", "p.name ASC, p.id ASC"),
    NAME_DESC("name,desc", "p.name DESC, p.id DESC"),
    UPDATED_AT_ASC("updatedAt,asc", "p.updated_at ASC, p.id ASC"),
    UPDATED_AT_DESC("updatedAt,desc", "p.updated_at DESC, p.id DESC");

    public static final ProductSort DEFAULT = UPDATED_AT_DESC;

    private final String param;
    private final String orderBy;

    ProductSort(String param, String orderBy) {
        this.param = param;
        this.orderBy = orderBy;
    }

    public static ProductSort parse(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT;
        }
        String normalized = value.replace(" ", "");
        for (ProductSort sort : values()) {
            if (sort.param.equalsIgnoreCase(normalized)) {
                return sort;
            }
        }
        throw ApiException.badRequest("Unsupported sort '" + value
                + "'. Use name,asc | name,desc | updatedAt,asc | updatedAt,desc");
    }

    String orderBy() {
        return orderBy;
    }
}
