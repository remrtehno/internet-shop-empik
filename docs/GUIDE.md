# Implementation guide

A practical walkthrough of how this repository actually works, written for someone who will maintain or defend it.
Paths are relative to the repository root; Java classes live under `backend/src/main/java/com/catalog`, frontend code
under `frontend/src`.

## 1. End to end in one paragraph

nginx (`frontend/nginx.conf`) serves the React SPA and forwards `/api/*` to the Spring Boot backend. The list page
reads its filters from the URL, asks `GET /api/products` through TanStack Query, and renders rows with completeness.
`ProductController` delegates reads to `ProductQueryService` (SQL via `ProductListRepository`) and writes to
`ProductCommandService` (JPA). Every write builds the complete new product state, resolves the category's inherited
attributes (`CategoryService.effectiveAttributes`), validates it with `ProductValidator`, and flushes a
version-guarded update in one transaction. Bulk updates are rows in `bulk_job` / `bulk_job_item`; a scheduled worker
(`BulkJobWorker` → `BulkJobRunner` → `BulkBatchProcessor`) processes them in batches of 250, one transaction each,
using the same validator. PostgreSQL holds everything; Flyway (`backend/src/main/resources/db/migration`) owns the
schema.

## 2. Why these technologies

| Choice | Why here |
|---|---|
| PostgreSQL | Foreign keys into dictionaries, transactions spanning products and metadata, recursive CTEs for the tree, `pg_trgm` for substring search, `COPY` for loading 4M rows, `FOR UPDATE SKIP LOCKED` for job claiming. |
| JPA for single-product writes | Aggregate-style write of a product and its value rows with `@Version` optimistic locking and orphan removal. |
| JdbcTemplate for reads and batches | List queries need projections, dynamic filters, recursive CTEs and per-page aggregates; bulk writes need set-based SQL. Entities would add N+1 risks and memory overhead. |
| Flyway | Versioned, reviewable schema; Hibernate only validates (`ddl-auto: validate`). |
| Testcontainers | Integration tests run against real PostgreSQL 16 (same image as Compose), so CTEs, constraints, locking and `ON CONFLICT` behave as in production. |
| TanStack Query | Server state with caching, invalidation and polling (bulk progress) without hand-written stores. |
| React Hook Form | Dynamic forms with 20+ fields without re-rendering the whole form on each keystroke. |
| MUI | Accessible, consistent components (Autocomplete, Table, Dialog) for a back-office UI. |

Decision records with alternatives: `docs/decisions/ADR-001` … `ADR-011`.

## 3. Important classes

| Class / file | Responsibility |
|---|---|
| `category/CategoryRepository` | Recursive CTEs: tree with paths (`findAllWithPaths`), paths for ids (`findPaths`), assignments along ancestor paths (`findAssignmentsAlongPath`). |
| `category/EffectiveAttributes` | Pure Java resolution of inherited attributes: union, resolved once, required if any, `inherited` flag, ordering. |
| `category/CategoryService` | Exposes effective attributes for one or many categories (many: one query for a whole bulk batch). |
| `product/domain/AttributeValue` | Sealed type of typed values: `Text`, `Number`, `Bool`, `DictionaryRef`. |
| `product/domain/AttributeValueParser` | Converts untyped JSON values into `AttributeValue` for a given attribute definition; rejects wrong JSON types, nulls, out-of-range numbers; trims text and drops blanks. |
| `product/domain/ProductValidator` | The single rule engine for a complete product state, including the ACTIVE invariant. |
| `product/domain/EanValidator` | 8/12/13/14 digits and GS1 check digit. |
| `product/persistence/ProductEntity` | Write model; `applyChanges` replaces the full state and always bumps `updatedAt`. |
| `product/persistence/ProductValueJdbcRepository` | Bulk-path SQL: `lockProducts` (`FOR UPDATE`), `loadValues`, `replaceAttributeValues`, `bumpVersions` (guarded). |
| `product/service/ProductCommandService` | Transactional create/update, category change policy, version check. |
| `product/query/ProductFilterSql`, `ProductSort`, `ProductListRepository` | Parameterized WHERE fragments shared by list and bulk; allowlisted ORDER BY; page/count/completeness queries. |
| `dictionary/DictionaryService`, `DictionaryValueRepository` | Search, id resolution, `ON CONFLICT` creation. |
| `bulk/BulkJobService` | Validates job requests, snapshots targets, exposes progress and items. |
| `bulk/BulkJobRunner`, `BulkBatchProcessor`, `BulkJobWorker`, `BulkJobRepository` | Claiming, batching, per-batch transaction, restart recovery, job SQL. |
| `common/error/GlobalExceptionHandler`, `ApiException` | ProblemDetail responses with codes; maps optimistic lock failures and known constraint names; hides internals. |
| `infrastructure/generator/CatalogDataGenerator` | Reproducible dataset via JDBC batches and `COPY`. |

## 4. Important SQL

* **Effective attributes** (`CategoryRepository.findAssignmentsAlongPath`): recursive `ancestry` CTE from each
  requested category up to the root, joined with `category_attribute` and `attribute`; Java then merges assignments
  per attribute (`EffectiveAttributes.resolve`).
* **Category subtree filter** (`ProductFilterSql.where`): `p.category_id IN (WITH RECURSIVE subtree AS (...) SELECT id
  FROM subtree)` with `depth < 64`.
* **Dictionary filter**: `EXISTS (SELECT 1 FROM product_attribute_value v WHERE v.product_id = p.id AND
  v.attribute_id = :a AND v.dictionary_value_id = :v)`: EXISTS, not JOIN, so multivalued attributes do not duplicate
  rows.
* **Completeness per page** (`ProductListRepository.completeness`): ancestry for the page's categories → distinct
  required attributes → `count(*) FILTER (WHERE EXISTS value row)` per product.
* **Bulk snapshot** (`BulkJobRepository`): `INSERT INTO bulk_job_item (job_id, product_id, expected_version) SELECT
  :jobId, p.id, p.version FROM product p WHERE <same filter>`.
* **Job claim**: `UPDATE bulk_job SET status='RUNNING' ... WHERE id = (SELECT id FROM bulk_job WHERE status='PENDING'
  ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING id`.
* **Guarded version bump** (`ProductValueJdbcRepository.bumpVersions`): `UPDATE product SET version = version + 1,
  updated_at = GREATEST(:now, updated_at + INTERVAL '1 microsecond') WHERE id = :id AND version = :expected`
  (strictly increasing, like `ProductEntity.applyChanges`); ids that updated 0 rows are returned to the caller.
* **Dictionary creation**: `INSERT ... ON CONFLICT ON CONSTRAINT uq_dictionary_value_normalized DO NOTHING RETURNING id`.
* **Invariant check**: `scripts/sql/verify-invariant.sql` (also `CatalogDataGenerator.INVARIANT_VIOLATIONS_SQL`, used
  by tests through `support/InvariantSql`).

## 5. Inherited attributes

`CategoryRepository.findAssignmentsAlongPath` returns every `(category_id, depth, required, attribute...)` on the path
from the category to the root. `EffectiveAttributes.resolve` groups by attribute id: one entry per attribute,
`required = any(required)`, `inherited = no assignment at depth 0`. The list's completeness SQL applies the same rule
with `SELECT DISTINCT category_id, attribute_id ... WHERE ca.required`. Tests: `EffectiveAttributesTest`,
`CategoryInheritanceIntegrationTest`, `ProductListIntegrationTest.listContainsPathAndCompletenessComputedFromInheritedRequiredAttributes`.

## 6. The ACTIVE invariant

1. Request values are parsed per attribute type (`AttributeValueParser`); blanks are dropped, so "populated" means a
   value row exists. The schema forbids blank text rows (`ck_pav_text_not_blank`).
2. `ProductValidator.validate(state, effective, membership)` checks applicability, types, cardinality, dictionary
   membership and, for ACTIVE, `isPopulated` for every `effective.required()`.
3. Call sites: `ProductCommandService.validate` (create, update, category change) and
   `BulkBatchProcessor.processInTransaction` (every bulk item). Both validate the **complete resulting state**, not the
   delta.
4. Validation and the write are in the same transaction, and the write is version-guarded, so a concurrent change
   that would make the validated state stale makes the write fail instead.

Tests: `ProductValidatorTest` (unit), `ProductApiIntegrationTest.rejectsActiveProductWithMissingRequiredAttributes`,
`...rejectsRemovalOfRequiredAttributeFromActiveProductAndKeepsStoredState`,
`BulkJobIntegrationTest.multivaluedAttributesAreReplacedAndActiveInvariantIsPreservedPerProduct`,
`ProductConcurrencyIntegrationTest.activeInvariantHoldsWhenActivationRacesWithRemovalOfARequiredValue`, and the
generator tests.

## 7. Transactions

* `ProductCommandService.create/update` are public `@Transactional` methods called from the controller (through the
  Spring proxy). `update` calls `products.flush()` before returning so the guarded UPDATE and constraint checks run
  inside the method; failures become 409/422 instead of surfacing at commit time.
* The bulk path does not use `@Transactional` at all: `BulkBatchProcessor` uses `TransactionTemplate`, so there is no
  self-invocation trap and the transaction boundary (one batch) is explicit in code.
* Bulk job creation (`BulkJobService.create`) is one transaction: job row plus snapshot.
* Dictionary creation runs without a surrounding transaction: one autocommitted `INSERT ... ON CONFLICT DO NOTHING`,
  plus a lookup of the existing row when the insert hits a conflict (for the 409 `existingValue`).
* `spring.jpa.open-in-view: false`: no lazy loading outside service methods.

## 8. Optimistic locking and why the parent version must change

JPA increments `@Version` only when the entity row itself is dirty. A PUT that changes only attribute values would
modify `product_attribute_value` rows and leave `product.version` unchanged; two users could then both save
attribute-only changes based on version 4 and the second would silently win. `ProductEntity.applyChanges` therefore
always sets `updatedAt` to a strictly increasing timestamp, which makes the product row dirty and forces
`UPDATE product SET ..., version = 5 WHERE id = ? AND version = 4`. The bulk path bumps the version explicitly with
the same guard. Tests: `ProductApiIntegrationTest.attributeOnlyChangeIncrementsVersionAndModificationTime`,
`ProductConcurrencyIntegrationTest.staleWriterThatAlreadyPassedTheVersionCheckIsStoppedByTheGuardedUpdate`.

## 9. How bulk updates stay consistent

* Snapshot at creation: target ids and their versions in `bulk_job_item`.
* Per batch, in one transaction: `lockProducts` (`SELECT ... ORDER BY id FOR UPDATE`, consistent lock order avoids
  deadlocks between batches and manual writes on several rows), version comparison with the snapshot, applicability,
  validation of the full new state, `replaceAttributeValues` (DELETE + INSERT for the batch), `bumpVersions`
  (guarded; it returns ids whose version no longer matched, and `BulkBatchProcessor` then throws so the batch rolls
  back and is retried product by product), `recordOutcomes` (items + counters).
* Because counters are updated in the same transaction as the items they count, `processedCount` always equals the
  number of non-PENDING items, even after a crash.
* Unexpected failure: rollback, retry each product alone; a product that still fails is recorded as FAILED
  `UNEXPECTED_ERROR` (`BulkBatchProcessorTest`).

## 10. Filter-based selection

The frontend never sends 200,000 ids. "Select all matching" stores a snapshot of the current filters and sends
`{mode: "FILTER", filters}`. The backend deserializes them into the same `ProductFilter` record used by
`GET /api/products`, so `ProductFilterSql` produces identical WHERE clauses for the list and the snapshot. Test:
`BulkJobIntegrationTest.filterSelectionIsSnapshottedBeforeProcessingEvenIfUpdatesChangeMembership`.

## 11. Handling about 4 million values

* Typed rows with two purpose-built indexes: `idx_pav_product_attribute (product_id, attribute_id)` for loading and
  completeness probes, and partial `idx_pav_dictionary_filter (attribute_id, dictionary_value_id, product_id) WHERE
  dictionary_value_id IS NOT NULL` for filters (index-only scans).
* Never load values for more than one page: list rows come from `product` only; completeness and paths are computed
  for the page's ids.
* Bulk writes are set-based per batch; generation uses `COPY`.
* Measured on 200,000 products / 3.89M values: list and filter requests 4–90 ms, bulk 4,500–5,000 products/s
  (`docs/PERFORMANCE.md`).

## 12. Indexes and the queries they serve

| Index | Query | Evidence |
|---|---|---|
| `idx_product_updated_at (updated_at, id)` | default sort; also drives filtered pages for frequent matches | PERFORMANCE Q1, Q5, Q9, Q11 |
| `idx_product_name (name, id)` | sort by name | Q4 |
| `idx_product_name_trgm` (GIN) | `name ILIKE '%term%'` for rare terms and counts | Q6, Q7 |
| `uq_product_ean (ean text_pattern_ops)` | uniqueness and EAN prefix search | Q8 |
| `idx_pav_dictionary_filter` | dictionary filter (EXISTS) | Q11–Q14 |
| `idx_pav_product_attribute` | completeness probes, value loading | Q15 |
| `idx_dictionary_value_trgm` | autocomplete for terms of 3+ characters | Q17 |
| `uq_dictionary_value_normalized` | uniqueness, browsing without a term | Q18 |

## 13. Frontend state

* `features/product-list/listUrlState.ts`: `parseListParams` sanitizes the URL into `ProductListParams`;
  `useProductListUrlState` writes changes back (search typing replaces history entries, other changes push; filter
  changes reset the page).
* `entities/product/api.ts`: `useProducts` (`keepPreviousData` for smooth paging), `useProduct` (`staleTime:
  Infinity`, so the form is not reset by background refetches), `useSaveProduct` (updates the detail cache with the
  response and invalidates lists).
* `features/product-list/useProductSelection.ts`: explicit ids or "all matching" filter snapshot; cleared when the
  filter key changes.
* `features/bulk-update/api.ts`: `useBulkJob` polls every second while PENDING/RUNNING; `BulkJobPage` invalidates
  product queries once when the job finishes. The editor refetches its product whenever it opens
  (`refetchOnMount: 'always'`), so it also sees jobs that finished while the job page was closed.

## 14. Dynamic forms

`ProductEditorPage` loads the product; `ProductForm` loads the category's effective attributes
(`useCategoryAttributes`, `GET /api/categories/{id}/attributes`). `DynamicAttributeForm` renders `AttributeField` per
definition, which picks `TextAttributeField` or `NumberAttributeField` (or `MultiValueField` instead of either when the
attribute is multivalued), `BooleanAttributeField` (always single-valued), or `DictionaryAttributeField` (which handles
multivalued attributes itself through a multi-select autocomplete). Values are stored in React Hook Form under `attributes.a<id>` (`formModel.attributeFieldName`;
numeric keys would become array indices). `formModel.toWriteRequest` converts form values to typed API values
(`entities/attribute/formValue.toApiValues`) and always sends every applicable attribute (`[]` for empty), matching
the PUT full-replacement semantics. `discardedOnCategoryChange` computes which filled values the new category would
drop, for the confirmation dialog. `ProductForm` maps server 422 `errors[]` to fields by `attributeId`.

## 15. Dictionary autocomplete

`DictionaryValueAutocomplete` debounces input by 300 ms and calls `useDictionarySearch` (an infinite query keyed by
dictionary id and query string, 20 per page; more pages load on scroll). Because results are cached per query
string, a slow response for an old query cannot replace the results of the current one. Server side,
`DictionaryService.search` lower-cases and LIKE-escapes the term and `DictionaryValueRepository.search` ranks prefix
matches first. In the editor, selected values take their labels from
`dictionaryValues` in the product payload. The list's dictionary filter (restored from the URL) and the bulk dialog
resolve labels with `useDictionaryValuesByIds` (`?ids=`). `CreateDictionaryValueDialog` posts a new value; a 409 selects `existingValue`.

## 16. Trade-offs and known limitations

See README "Simplifications and future improvements" and `docs/PERFORMANCE.md` "Known limits". The most important:
offset pagination with exact counts; one bulk worker thread with single-instance restart recovery; no category or
attribute administration (so no API can retroactively invalidate ACTIVE products); substring search without
relevance; no authentication or audit trail.

## 17. Questions and answers

**1. Where exactly is the ACTIVE invariant enforced, and how do you know no write path bypasses it?**
In `ProductValidator.validate`, called from `ProductCommandService.validate` (create/update/category change) and
`BulkBatchProcessor.processInTransaction`. These are the only code paths that write `product_attribute_value` or
`product.status` (the generator aside, which is checked by SQL). Integration tests cover each path, and
`activeInvariantViolations()` in `support/IntegrationTest` runs the invariant SQL after concurrent scenarios.

**2. Why not enforce the invariant with database triggers or constraints?**
It depends on the category's inherited assignments (recursive), attribute types and dictionaries. A trigger would
have to re-run that logic for every value row change, also during multi-row updates where intermediate states are
temporarily invalid. Application validation of the complete resulting state inside the transaction, plus the
version guard, gives the same guarantee with readable code and field-level error messages.

**3. Could two concurrent requests both pass validation and together produce an invalid ACTIVE product?**
No. `update` locks the product row before reading it, so the second request waits until the first commits, then
sees version N+1 and fails the version check with 409. Even without the lock, the second's `UPDATE ... WHERE version
= N` would update 0 rows. Each committed state was fully validated. Test:
`ProductConcurrencyIntegrationTest.activeInvariantHoldsWhenActivationRacesWithRemovalOfARequiredValue`.

**4. Why does `ProductEntity.applyChanges` manipulate `updatedAt` instead of letting Hibernate handle versioning?**
Hibernate bumps `@Version` only when the product row is dirty. Attribute-only changes touch only child rows. Setting
a strictly increasing `updatedAt` guarantees a dirty parent and therefore a version increment, even if the clock goes
backwards or the request changes nothing.

**5. Why check `request.version()` explicitly if JPA already does optimistic locking?**
JPA's check happens at flush and compares with the version loaded in this transaction, not the version the user
loaded minutes ago. Without the explicit check, a user editing version 3 could overwrite version 7. The explicit
check handles stale clients. Because `update` loads the row `FOR UPDATE`, nobody can commit between the check and the
flush; the guarded UPDATE remains as a second line of defense (exercised by
`staleWriterThatAlreadyPassedTheVersionCheckIsStoppedByTheGuardedUpdate`, which bypasses the lock).

**6. Why `products.flush()` inside `update`?**
So the guarded UPDATE runs before the method returns: the response carries the new version, and an
`OptimisticLockingFailureException` is raised inside the request handling and mapped to 409 by
`GlobalExceptionHandler`, rather than escaping at transaction commit after the response was built.

**7. How does the category change policy work in code?**
`ProductCommandService.update` computes `categoryChanged` and passes it as `dropInapplicable` to `parseAttributes`:
values for attributes not in the new category's `EffectiveAttributes` are skipped instead of reported. The remaining
state is validated for the new category, so an ACTIVE product missing new required attributes gets 422 unless the
request sets `DRAFT`. Tests: `categoryChangeKeepsSharedValuesAndDropsInapplicableOnes`,
`activeProductCategoryChangeIsRejectedWhenNewRequiredAttributesAreMissingUnlessSetToDraft`.

**8. How are heterogeneous attribute values handled type-safely?**
The request keeps values as `List<Object>` (raw JSON scalars). `AttributeValueParser.parse(definition, values,
field)` converts them only once the attribute type is known: JSON strings for TEXT, JSON numbers (BigDecimal, range
and scale checked) for NUMBER, JSON booleans for BOOLEAN, positive integers for DICTIONARY. Everything downstream works
with the sealed `AttributeValue` type. `AttributeValueParserTest` covers wrong JSON types and nulls.

**9. How is a dictionary value from the wrong dictionary rejected?**
`DictionaryMembershipLoader` loads `dictionary_id` for every referenced value id in one query;
`ProductValidator.validateValues` compares it with the attribute's `dictionaryId`. Unknown ids fail the same way.
Test: `ProductApiIntegrationTest.rejectsInvalidDictionaryReferencesRegardlessOfStatus`.

**10. What prevents duplicate dictionary values under concurrency?**
The unique constraint on `(dictionary_id, normalized_value)` with `normalized_value` generated as `lower(value)`, and
`INSERT ... ON CONFLICT DO NOTHING`. Two concurrent requests: one inserts, the other inserts nothing and returns the
existing row as 409. Test: `DictionaryIntegrationTest.concurrentCreationOfTheSameValueYieldsExactlyOneRow` and
`databaseConstraintRejectsDuplicatesEvenWithoutTheService`.

**11. Why a generated column instead of normalizing in Java?**
The rule then holds for every writer, including the generator and manual SQL, and the unique index can be used for
both lookup and uniqueness. The CHECK `value = btrim(value, ...)` ensures trimmed storage so `lower(value)` is enough.

**12. How does the list avoid N+1 queries?**
`ProductQueryService.list` runs a fixed number of queries per page: page rows, count (skipped for a short first
page), completeness for the page ids (one CTE query), category paths for the page's category ids (one CTE query).

**13. Why EXISTS for the dictionary filter instead of a JOIN?**
A multivalued attribute can have several matching rows per product; a JOIN would duplicate products and break
pagination and counts. EXISTS is a semi-join. Test: `ProductListIntegrationTest.statusAndDictionaryFiltersUseExistsWithoutDuplicatingRows`.

**14. How is SQL injection prevented in dynamic queries?**
`ProductFilterSql` assembles WHERE clauses from constant fragments; user values are bind parameters. `ProductSort`
maps the `sort` parameter to one of four constant ORDER BY strings and rejects anything else (400). LIKE wildcards in
user input are escaped (`escapeLike`).

**15. Why is the sort tiebreaker `id` important?**
`updated_at` and `name` are not unique (the generator creates many identical names). Without a unique tiebreaker,
PostgreSQL may return equal rows in different orders across pages, causing duplicates or gaps. Test:
`ProductListIntegrationTest.paginationIsDeterministicWithIdTieBreakerForEqualSortKeys`.

**16. What limits protect the database from unbounded requests?**
`size` 1–100 and `page` ≤ 10,000 (`PageParams`), dictionary `size` ≤ 100 and `ids` ≤ 100, dictionary query length ≤
200, bulk IDS ≤ 10,000 (FILTER for more), category and attribute lists are bounded by design (~500 / ~300 rows).

**17. Why is the bulk snapshot taken at creation rather than when processing starts?**
"All matching products" should mean what the user saw when confirming. Taking versions at creation also lets the
processor detect products edited afterwards and report them as CONFLICT instead of overwriting newer manual work.

**18. What happens if a product is edited manually while its batch is being processed?**
The batch holds `FOR UPDATE` locks on its products. A manual save locks the product row first
(`ProductRepository.findByIdForUpdate`), so it waits for the batch to commit, then sees the new version and gets 409
with `currentVersion`; the user reloads and sees the bulk value. If the manual save commits first, the batch sees a
different version and records CONFLICT. Both paths lock the product row before value rows, so they cannot deadlock.
Tests: `BulkJobIntegrationTest.concurrentManualAndBulkWritesNeverLoseAnUpdate`,
`ProductConcurrencyIntegrationTest.manualUpdateQueuedBehindABulkBatchLockGetsAConflictWithTheCurrentVersion`.

**19. Why batches of 250 and not one transaction per job or per product?**
One transaction per job would hold locks on up to 200,000 rows for minutes and lose all progress on failure. One per
product would multiply commits. 250 keeps lock time short and still achieves ~5,000 products/s.

**20. How is progress kept correct if the process crashes mid-batch?**
Item statuses and job counters are written in the same transaction as the product changes. A crash rolls back the
whole batch: its items stay PENDING and counters unchanged. On restart, `BulkJobWorker.afterSingletonsInstantiated` sets
RUNNING jobs back to PENDING and the runner continues with PENDING items. Test:
`BulkJobIntegrationTest.interruptedJobIsResumedFromItsRemainingPendingItems`.

**21. Why `TransactionTemplate` in the bulk processor?**
The batch method is called from another method of the same component (including the item-by-item retry). With
`@Transactional`, self-invocation would bypass the proxy and silently run without a transaction. `TransactionTemplate`
makes the boundary explicit and testable (`BulkBatchProcessorTest` uses a mocked transaction manager).

**22. What does `FOR UPDATE SKIP LOCKED` buy you with a single worker?**
Nothing functionally today, but the claim is atomic: two pollers (a second instance, or a test calling
`runPendingJobs` while the worker runs) can never claim the same job. Restart recovery is the part that still assumes
one instance.

**23. Why are products that do not have the attribute SKIPPED rather than FAILED?**
It is an expected business outcome (the selection mixed categories), not an error of the system. FAILED is reserved
for missing products and unexpected errors; SKIPPED also covers results that would violate validation, such as
clearing a required attribute of an ACTIVE product.

**24. How does the multivalued replacement work in bulk?**
`ProductState.withReplacedValues(attributeId, values)` replaces the attribute's whole list in the in-memory state for
validation, and `replaceAttributeValues` deletes all rows of that attribute for the batch's valid products and inserts
the new ones. An empty list clears the attribute. Test:
`BulkJobIntegrationTest.multivaluedAttributesAreReplacedAndActiveInvariantIsPreservedPerProduct`.

**25. How is completeness computed and why is it not stored?**
Per page, in SQL (`ProductListRepository.completeness`), and in Java for details (`Completeness`). Storing it would
require recomputing thousands of products when a category's required attributes change; computing it costs about
1 ms per page (ADR-006).

**26. How does the category subtree filter scale?**
The recursive CTE runs over the 500-row category table (sub-millisecond), producing an IN list of category ids.
PostgreSQL then either walks `idx_product_updated_at` and filters (frequent categories, first page) or uses a hash
semi-join (counts). PERFORMANCE Q9/Q10.

**27. Why is the count sometimes the slowest part of a list request, and what would you do about it?**
It must visit every matching row (17 ms for all 200k, 56 ms for a 34k-product dictionary filter). At larger scale: an
estimated count for broad queries, a capped count ("10,000+"), or keyset pagination without totals.

**28. How does the generator guarantee valid data without going through the API?**
It builds each product from its category's effective attributes, always fills required ones for ACTIVE products,
enforces type and cardinality by construction, then runs the invariant SQL and fails on any violation.
`DataGeneratorIntegrationTest.generatedActiveProductsPassApplicationValidationWhenSavedUnchanged` saves generated
products back through the API unchanged.

**29. How is accidental data loss by the generator prevented?**
It is disabled unless `catalog.generator.enabled=true`; the default mode `if-empty` skips any non-empty catalog;
`reset` must be set explicitly; `scripts/generate-data.sh` asks for confirmation. Test:
`ifEmptyModeNeverTouchesAnExistingCatalogAndResetIsDeterministic`.

**30. How are errors kept safe for the frontend?**
`GlobalExceptionHandler` returns ProblemDetail with a code and a generic message. Known constraint names are mapped
to business codes (`EAN_ALREADY_EXISTS`), other integrity violations become 409 `DATA_INTEGRITY_VIOLATION`, lock
conflicts 409 `CONCURRENT_MODIFICATION`, and everything else 500 `INTERNAL_ERROR`; no exception message is returned; `server.error.include-stacktrace: never`. Details are logged server-side.

**31. How does the frontend map server validation errors to dynamic fields?**
Each `errors[]` item carries `field` and, for attribute errors, `attributeId`. The editor calls `setError` on
`attributes.a<attributeId>` or on the named field, and lists all messages in `ValidationErrors`. Test:
`ProductEditorPage.test.tsx` (422 mapping).

**32. What happens in the UI on a version conflict?**
`useSaveProduct` rejects with an `ApiError` of code `VERSION_CONFLICT`; `ConflictDialog` opens. "Reload latest"
refetches the product and resets the form; "Keep editing" keeps local edits (saving again still conflicts until the
user reloads). Test in `ProductEditorPage.test.tsx`; the server side is `ProductApiIntegrationTest` and
`ProductConcurrencyIntegrationTest`.

**33. Why is list state in the URL and selection not?**
Filters, sort and page are navigation state that should survive reloads and be shareable. A selection of explicit ids
is transient and potentially large; it is kept in component state and cleared when the filters change so a bulk job
cannot target products the user no longer sees.

**34. How does the UI avoid showing stale autocomplete results?**
Results are cached per (dictionary, query) key; the component renders the data of the current debounced key only, so
a late response for an older query fills its own cache entry but is not displayed.

**35. How is bulk progress shown without hammering the server?**
`useBulkJob` polls `GET /api/bulk-jobs/{id}` every second only while the status is PENDING or RUNNING; the problems
list polls every 2 s while running; polling stops at COMPLETED/FAILED and `BulkJobPage` invalidates product queries once.

**36. What would break first with several backend instances?**
Restart recovery: each instance's startup re-queues all RUNNING jobs, including jobs another instance is processing.
(Within one instance, recovery runs in `BulkJobWorker.afterSingletonsInstantiated`, before the scheduler starts.)
Claiming is already safe (`SKIP LOCKED`); a `locked_until` lease renewed per batch would fix recovery.

**37. What is not verified?**
Multi-instance deployment, sustained concurrent load, browsers other than Chromium, an automated accessibility audit.
Performance figures come from one machine with a warm cache.

**38. Which tests would you read first?**
`ProductValidatorTest` (rules), `ProductApiIntegrationTest` (API behavior and category change),
`ProductConcurrencyIntegrationTest` and `BulkJobIntegrationTest` (consistency under concurrency), `frontend/e2e/catalog.spec.ts`
(user flows).
