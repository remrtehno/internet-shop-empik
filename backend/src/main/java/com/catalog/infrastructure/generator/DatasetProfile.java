package com.catalog.infrastructure.generator;

/**
 * Dataset sizes. Both profiles include the 50,000-value publisher dictionary so autocomplete over a large
 * dictionary can be demonstrated even with the small dataset.
 *
 * @param optionalFillRate probability that an optional attribute gets a value (tunes values per product)
 */
public enum DatasetProfile {
    SMALL(5_000, 120, 120, 50_000, 0.75),
    FULL(200_000, 500, 300, 50_000, 0.75);

    final int products;
    final int categories;
    final int attributes;
    final int publisherValues;
    final double optionalFillRate;

    DatasetProfile(int products, int categories, int attributes, int publisherValues, double optionalFillRate) {
        this.products = products;
        this.categories = categories;
        this.attributes = attributes;
        this.publisherValues = publisherValues;
        this.optionalFillRate = optionalFillRate;
    }
}
