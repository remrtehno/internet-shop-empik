package com.catalog.support;

import com.catalog.infrastructure.generator.CatalogDataGenerator;

/** Same query as {@code scripts/sql/verify-invariant.sql}: ACTIVE products missing an effective required attribute. */
public final class InvariantSql {

    public static final String VIOLATIONS = CatalogDataGenerator.INVARIANT_VIOLATIONS_SQL;

    private InvariantSql() {
    }
}
