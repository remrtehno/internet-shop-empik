# Performance verification (full dataset)

All numbers below were measured on 2026-12-08 on one developer machine. They are single-machine measurements, not
benchmarks: they show plan shapes and orders of magnitude, and they can be reproduced with the scripts listed at the
end. Nothing here is extrapolated.

## Environment

| Item | Value |
|---|---|
| Host | Apple M4 Pro (14 cores), 48 GB RAM, macOS |
| Docker | colima VM: 4 vCPU, 8 GiB RAM, Docker Engine 29 |
| PostgreSQL | 16.16 (`postgres:16-alpine`), `shared_buffers=256MB`, `work_mem=16MB`, `maintenance_work_mem=256MB` (same settings as `docker-compose.yml`) |
| Backend | Spring Boot jar on the host JVM (Temurin 25.0.3, compiled for release 21), connecting to the containerized PostgreSQL on port 55432 |
| Client | `curl` on the same host (`scripts/perf/measure-api.sh`) |

The database ran in a separate container (`catalog-perf`) with the same image and settings as the Compose `postgres`
service, so that measurements did not interfere with the Compose stack used for end-to-end tests.

## Dataset

Generated with `catalog.generator.profile=full`, default seed `20261208`, mode `reset`:

| | Count |
|---|---|
| Categories | 500 (10 roots, every root reaches 6 levels) |
| Attributes | 300 (TEXT / NUMBER / BOOLEAN / DICTIONARY, some multivalued) |
| Category-attribute assignments | 1,452 |
| Dictionaries / values | 11 / 50,439 (publisher dictionary: 50,000 values) |
| Products | 200,000 (139,814 ACTIVE, 60,186 DRAFT) |
| Attribute values | 3,890,374 generated (about 19.5 per product) |
| Products per category | min 141, max 17,168, average 593.5 (Zipf-like skew) |
| EANs | unique; EAN-13 plus an EAN-8 for every 50th product, spread evenly over prefixes |

Generation time: **100.5 s** for the full dataset (`Dataset generated in 100483 ms`), including `COPY` of products
and values in 10,000-product chunks with all indexes in place, followed by `ANALYZE`. Peak JVM resident memory of the
generator process was about 380 MB (`/usr/bin/time -l`, measured on an earlier run of the same profile). The small
profile (5,000 products, about 75,000 values) takes 1.8–3.6 s; that is what Docker Compose seeds on first start.

**Invariant check:** `scripts/sql/verify-invariant.sql` returned **0** ACTIVE products missing an effective required
attribute right after generation (also checked inside the generator, which fails if it is not 0), and again **0**
after the bulk-job measurements below.

Storage after generation plus the bulk-job measurements: database 758 MB; `product_attribute_value` 552 MB total
(244 MB heap; `idx_pav_dictionary_filter` 110 MB, `idx_pav_product_attribute` 110 MB, primary key 88 MB); `product`
127 MB total (41 MB heap, enlarged by the about 213k bulk product updates before vacuum).

## SQL plans (`EXPLAIN (ANALYZE, BUFFERS)`)

`scripts/perf/explain.sql` contains the exact SQL produced by `ProductListRepository`, `ProductFilterSql` and
`DictionaryValueRepository`, with literal parameters. Execution times are from a warm cache, measured right after
generation (before the bulk jobs).

| # | Query | Plan (main nodes) | Execution |
|---|---|---|---|
| Q1 | List, first page, default sort | Index Scan Backward `idx_product_updated_at`, stops after 25 rows | 0.12 ms |
| Q2 | Total count, no filter | Seq Scan `product` (200k rows) | 17.7 ms |
| Q3 | Last page, `OFFSET 199975` | Index Scan Backward `idx_product_updated_at`, reads and discards 200k rows | 95.4 ms |
| Q4 | Sort by name, `OFFSET 100000` | Index Scan `idx_product_name`, 100,025 rows | 46.2 ms |
| Q5 | Search `%silent%` (8,009 matches), page | Index Scan Backward on `updated_at`, filter until 25 matches | 0.59 ms |
| Q6 | Same search, count | Bitmap Index Scan `idx_product_name_trgm`, 8,009 rows | 8.0 ms |
| Q7 | Rare search (`%harbor 4%`, 26 matches), page | Bitmap Index Scan `idx_product_name_trgm`, then sort | 1.3 ms |
| Q8 | Digits search `4006`: name ILIKE OR EAN prefix | BitmapOr of `idx_product_name_trgm` and `uq_product_ean` (`text_pattern_ops` range `>= '4006' AND < '4007'`), 20 rows | 0.59 ms |
| Q9 | Root category subtree (Electronics, 108 categories, 39,565 products), page | Recursive CTE over `category` (500 rows), Nested Loop Semi Join walking `idx_product_updated_at` | 1.7 ms |
| Q10 | Subtree (Automotive, 76 categories) and `status=DRAFT`, count | Hash Semi Join, Seq Scan `product` filtered by status | 17.0 ms |
| Q11 | Popular dictionary value (Brand, 34,196 products), page | Nested Loop Semi Join: `idx_product_updated_at` + Index Only Scan `idx_pav_dictionary_filter` per row | 1.1 ms |
| Q12 | Same filter, count | Index Only Scan `idx_pav_dictionary_filter` (34,196), HashAggregate, `product_pkey` lookups | 55.9 ms |
| Q13 | Rare publisher value (1 product), page | Index Only Scan `idx_pav_dictionary_filter`, then `product_pkey` | 0.14 ms |
| Q14 | Search + subtree + dictionary filter combined | Index Only Scan `idx_pav_dictionary_filter` (1,000 rows) drives the join, top-N sort | 7.5 ms |
| Q15 | Completeness for one page of 25 products | Recursive ancestry for the page's categories, `idx_pav_product_attribute` EXISTS probes | 1.1 ms |
| Q16 | Autocomplete `%lo%` (2 characters) in 50k values | Seq Scan `dictionary_value` (3,920 matches), top-N heapsort | 6.8 ms |
| Q17 | Autocomplete `%lotus ar%` | Bitmap Index Scan `idx_dictionary_value_trgm` (25 rows) | 0.51 ms |
| Q18 | Dictionary browse without a term | Index Scan `uq_dictionary_value_normalized` (dictionary_id, normalized_value) | 0.12 ms |

Observations:

* The planner chooses different strategies for frequent vs rare terms (Q5 vs Q7, Q11 vs Q13), which is why both
  the B-tree on `(updated_at, id)` and the trigram index are kept. Every secondary index on `product`,
  `product_attribute_value` and `dictionary_value` appears in these plans except `idx_product_category`, which
  `pg_stat_user_indexes` shows in use (2,845 scans) by statements outside this set; they were not attributed
  individually. `product_attribute_value_pkey` had 0 scans: it exists because the JPA entity needs an id,
  and value rows are always reached through `idx_pav_product_attribute`.
* For a two-character term (Q16) PostgreSQL correctly prefers a sequential scan: trigram indexes cannot narrow a
  pattern shorter than three characters, and 50k rows scan in under 7 ms.
* The most expensive parts of a list request are the **count** (Q2, Q10, Q12: 17–56 ms) and **deep OFFSET pages**
  (Q3, Q4: 46–95 ms). Both grow linearly with the number of matching rows.
* The dictionary filter (Q12) is answered from `idx_pav_dictionary_filter` alone (Index Only Scan, 0 heap fetches).

## API timings

`scripts/perf/measure-api.sh` (one warm-up, then 7 runs; median of curl `time_total`, including JSON serialization
and HTTP on localhost). Each product list request executes the page query, the count (skipped when the first page is
not full), completeness for the page, and category paths for the page.

| Request | Median |
|---|---|
| List, first page (`/api/products`) | 17.5 ms |
| List, sort by name | 16.5 ms |
| List, page 4,000 (offset 100k) | 52.3 ms |
| List, last page (offset 199,975) | 90.0 ms |
| Search, common substring (`silent`) | 17.7 ms |
| Search, no matches (`xyzzy`) | 5.3 ms |
| Search, EAN prefix (`4006`) | 9.4 ms |
| Filter, root category subtree (Electronics) | 15.2 ms |
| Filter, status + category subtree | 23.2 ms |
| Filter, popular dictionary value (Brand, 34k products) | 38.2 ms |
| Filter, rare publisher value | ~7 ms (6 runs, measured separately) |
| Search + category + dictionary combined | 15.4 ms |
| Product details | 9.8 ms |
| Category tree (500 categories) | 6.3 ms |
| Effective attributes of a level-6 category | 5.8 ms |
| Autocomplete, 2-character term (50k dictionary) | 9.3 ms |
| Autocomplete, multi-word prefix | 6.2 ms |
| Autocomplete, infix (`verse`) | 6.6 ms |
| Dictionary first page without a term | 4.0 ms |

## Bulk jobs

`scripts/perf/measure-bulk.sh` creates a FILTER job and reads processing time from the job's own `startedAt` and
`finishedAt`. Batch size 250 products per transaction (`catalog.bulk.batch-size`).

| Job | Products | Creation (snapshot) | Processing | Outcome |
|---|---|---|---|---|
| Brand := value, filter `categoryId=2` (Electronics subtree) | 39,565 | 248 ms | 8.8 s (4,491/s) | 39,565 updated |
| Brand := value, filter `status=ACTIVE` | 139,814 | 706 ms | 27.7 s (5,051/s) | 133,551 updated, 6,263 skipped with `ATTRIBUTE_NOT_APPLICABLE` (Books has no Brand attribute) |
| Repeat of the first job | 39,565 | 261 ms | 8.2 s (4,810/s) | 39,565 updated (a bulk write always bumps the version, like a no-op PUT) |

Creation is a single `INSERT ... SELECT` of product ids and versions into `bulk_job_item`, so the request returns
quickly even for 140k products. Each batch holds row locks on at most 250 products for the duration of one short
transaction, so concurrent manual edits wait at most for one batch (API latency during a running job was not
measured separately).

## Index decisions

No index was added or removed as a result of these measurements: every measured request completes in under
100 ms at this scale, and the existing indexes are used as intended (see observations above). Candidates considered and
rejected for now:

* `product (category_id, status)`: would turn Q10 from a 17 ms sequential scan into an index scan, but the gain is
  small and the index would have to be maintained on every write.
* A covering index for counts: counts are linear in matching rows by nature; the better fix is architectural (below).

## Known limits and what would change at larger scale

* **Deep pages:** OFFSET pagination costs O(offset). The API caps `page` at 10,000. Keyset (seek) pagination on
  `(updated_at, id)` / `(name, id)` would make every page O(page size); it was not implemented because the UI needs
  "jump to page N" and total counts.
* **Exact counts:** the count runs on every non-trivial page request. At millions of products, an estimated count
  (`EXPLAIN` row estimate or `pg_class.reltuples`) or a "more than 10,000" cap would be preferable.
* **Substring search:** the trigram index handles `ILIKE '%term%'` well for terms of three or more characters. For
  relevance ranking, stemming or typo tolerance, a dedicated search engine (OpenSearch) fed by change events would
  be needed.
* **Bulk throughput:** about 5,000 products/s with one worker thread. Several application instances would need the
  worker's `FOR UPDATE SKIP LOCKED` claim (already in place) plus a lease/heartbeat instead of the single-instance
  startup requeue.
* **Measurement caveats:** prepared statements may switch to generic plans after five executions; the API timings
  above include that effect because each request ran eight times, but the `EXPLAIN` output uses literal values
  (custom plans). Caches were warm.

## Reproducing

```bash
# Full dataset into the Compose database (asks for confirmation, deletes existing catalog data)
scripts/generate-data.sh full

# SQL plans
docker compose exec -T postgres psql -U catalog -d catalog < scripts/perf/explain.sql

# API timings and bulk job timing (ids in the scripts refer to the default seed)
BASE=http://localhost:8080 scripts/perf/measure-api.sh
BASE=http://localhost:8080 scripts/perf/measure-bulk.sh '{"categoryId":2}' 1 50002

# Invariant
docker compose exec -T postgres psql -U catalog -d catalog < scripts/sql/verify-invariant.sql
```
