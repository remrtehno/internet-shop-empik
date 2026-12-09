# ADR-005: Database-backed bulk jobs with a snapshot and a single bounded worker

Status: accepted

## Context

Bulk updates set one attribute on a selection of products: explicit ids or "everything matching the current
filters" (up to all 200,000 products). They must not block the HTTP request, must report per-product results,
must keep the ACTIVE invariant per product, must not lose concurrent manual edits, and must survive a restart.

## Decision

* `POST /api/bulk-jobs` (`BulkJobService.create`) validates the attribute and values, then in one transaction inserts
  a `bulk_job` row and snapshots the targets into `bulk_job_item (job_id, product_id, expected_version)`. FILTER
  selections use one `INSERT ... SELECT` with the same `ProductFilterSql` as the product list; explicit ids (max
  10,000) that do not exist are stored with version `-1` and reported as `PRODUCT_NOT_FOUND`. Returns 202.
* `BulkJobWorker` polls every second on the single scheduler thread; `BulkJobRunner` claims the oldest PENDING job
  with `UPDATE ... WHERE id = (SELECT ... FOR UPDATE SKIP LOCKED)` and processes PENDING items in batches of 250.
* Each batch is one `TransactionTemplate` transaction (`BulkBatchProcessor`): lock products, check version and
  applicability, validate the resulting state with `ProductValidator`, write values, bump versions, and record item
  outcomes and job counters, all in the same transaction. Outcomes: UPDATED, SKIPPED (not applicable / invalid
  result), CONFLICT (version changed since creation), FAILED (missing product / unexpected error).
* If a batch throws unexpectedly, it is rolled back and retried item by item, each in its own transaction.
* On startup, jobs left RUNNING are set back to PENDING; processing resumes at the remaining PENDING items.

## Reasoning

* The job and its progress are rows, so the state is durable, queryable by the UI (`GET /api/bulk-jobs/{id}`,
  `/items?outcome=PROBLEMS`) and consistent with the product changes (same transaction).
* The snapshot fixes the meaning of "all matching products" at the moment the user clicked; updates that change
  filter membership during processing do not add or remove targets
  (`BulkJobIntegrationTest.filterSelectionIsSnapshottedBeforeProcessingEvenIfUpdatesChangeMembership`).
* Batches bound lock duration and transaction size; measured 4,500–5,000 products/s (`docs/PERFORMANCE.md`).
* No extra infrastructure to run, secure or monitor.

## Trade-offs

* One worker thread processes jobs sequentially; a 140k-product job delays the next job by about 30 s.
* Restart recovery assumes a single backend instance. With several instances, a job RUNNING on another node would be
  re-queued; this would need a lease/heartbeat column.
* The snapshot can contain products deleted later (reported as FAILED) and cannot include products created later
  (by design).

## When a message broker becomes preferable

Many job types, multiple producers/consumers across services, very high job volume, or the need to scale workers
independently of the API. Kafka/RabbitMQ would then carry work items, while the job table would still hold results
for the UI.
