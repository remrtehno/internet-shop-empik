# ADR-003: Category hierarchy as an adjacency list with recursive CTEs

Status: accepted

## Context

About 500 categories, up to 6 levels. Needed operations: effective (inherited) attributes of a category, category
paths for list rows, and "category including all descendants" for the product filter and bulk FILTER selections.

## Decision

`category.parent_id` (adjacency list) and `WITH RECURSIVE` queries:

* ancestors: `CategoryRepository.findAssignmentsAlongPath`, `CategoryRepository.findPaths`, completeness in
  `ProductListRepository.completeness`;
* descendants: `ProductFilterSql` builds `p.category_id IN (WITH RECURSIVE subtree ...)`.

Every recursion carries a `depth < 64` guard so a corrupted cycle cannot loop forever.

## Reasoning

* The tree is tiny (500 rows) and recursion over it costs well under a millisecond (`docs/PERFORMANCE.md` Q9: the
  recursive union reads 27 buffers).
* Moving or re-parenting a category is a single-row update; there is nothing to keep in sync.
* No extension (`ltree`) or trigger-maintained structure is needed.

## Trade-offs

* Each query that needs ancestors or descendants repeats a recursive CTE. The SQL is longer, but kept in a few
  repository methods.
* Cycle prevention relies on the depth guard and the `ck_category_not_own_parent` CHECK; there is no category write
  API, so cycles could only come from manual SQL.

## Alternatives

* **Closure table** (`category_closure(ancestor, descendant, depth)`): constant-time ancestor/descendant joins, but
  every move rewrites many rows. Preferable with tens of thousands of categories or very frequent subtree queries
  in hot paths.
* **Materialized path** (`'1/7/42'` or `ltree`): fast prefix queries for descendants, but paths must be rewritten on
  moves. Preferable when the hierarchy is large and nearly static.
