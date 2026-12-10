package com.catalog.dto;

import java.util.List;

import com.catalog.model.ProductFilter;

/**
 * @param values replacement values for the attribute (whole collection for multivalued attributes; [] clears it)
 */
public record BulkJobRequest(Selection selection, Long attributeId, List<Object> values) {

    public enum SelectionMode { IDS, FILTER }

    /**
     * Either explicit ids or the same filters the product list uses. FILTER selections are resolved on the server,
     * so the client never sends tens of thousands of ids.
     */
    public record Selection(SelectionMode mode, List<Long> productIds, ProductFilter filters) {
    }
}
