# ADR-006: Completeness computed per page, not stored

Status: accepted

## Context

The product list shows "filled / total" required attributes for each row. Required attributes depend on the
category's inherited assignments, which can change independently of products.

## Decision

`ProductListRepository.completeness(ids)` computes completeness only for the product ids of the current page, in one
SQL statement: recursive ancestry for the page's distinct categories, distinct required attributes per category,
and an `EXISTS` probe per (product, required attribute) on `idx_pav_product_attribute`. Product details use the same
rules in Java (`Completeness`, `ProductValidator.isPopulated`).

## Reasoning

* Always correct: changing a category's required attributes immediately changes completeness, with no counters to
  recompute for thousands of products.
* Cheap at page size: 1.1 ms for 25 products on the full dataset (`docs/PERFORMANCE.md` Q15), one query per page
  instead of one per row.

## Trade-offs

* Not filterable or sortable by completeness without computing it for all matching products.
* The SQL duplicates the inheritance rule implemented in Java (`EffectiveAttributes`); both are covered by tests
  (`EffectiveAttributesTest`, `ProductListIntegrationTest.listContainsPathAndCompletenessComputedFromInheritedRequiredAttributes`).

## When stored counters become preferable

If users need to filter or sort by completeness ("show the 1,000 least complete products") or completeness feeds
reports. Then a stored `missing_required_count` maintained on product writes and recomputed by a job when category
assignments change would be justified.
