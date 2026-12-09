# ADR-004: Optimistic locking with one explicit version protocol for all writers

Status: accepted

## Context

Several employees can edit the same product, and bulk jobs can update products while people edit them. No write
may silently overwrite another one ("lost update"), including writes that change only attribute values.

## Decision

* `product.version` is the single concurrency token, exposed in the API. `PUT /api/products/{id}` must carry the
  version the client loaded.
* Manual writes (`ProductCommandService.update`): the product row is loaded with `SELECT ... FOR UPDATE`
  (`ProductRepository.findByIdForUpdate`, the same lock order as bulk batches: product row before value rows), then
  explicit check `request.version == current version` (409 with `currentVersion`), then JPA `@Version` performs
  `UPDATE product ... SET version = version + 1 WHERE id = ? AND version = ?` on flush as a second line of defense.
  `ProductEntity.applyChanges` always sets a strictly increasing `updated_at`, so the product row is dirty even when
  only child value rows change, and the version is always incremented. The service flushes inside the transaction,
  so any concurrent commit that slipped through surfaces as `ObjectOptimisticLockingFailureException`, mapped to 409
  `VERSION_CONFLICT`.
* Bulk writes (`BulkBatchProcessor`): rows are locked `SELECT ... FOR UPDATE` in id order, compared with the version
  captured at job creation, and updated with the same guarded `UPDATE ... WHERE version = expected`
  (`ProductValueJdbcRepository.bumpVersions`).

## Reasoning

* Edits are long (a person filling a form) and conflicts are rare; holding database locks across user think time is
  not possible over HTTP anyway.
* One token for both paths means a bulk job never overwrites a manual edit made after the job was created (reported
  as CONFLICT), and a manual save based on a version older than a bulk update gets 409.
* The short `FOR UPDATE` locks are pessimistic, but only for one request or one batch transaction, never across user
  think time. A manual save that arrives during a bulk batch waits for that batch (milliseconds) and then gets a clean
  409 with the version the batch committed.

Verified by `ProductConcurrencyIntegrationTest` (two real threads with the same version: exactly one wins; a stale
writer that already passed the version check is stopped by the guarded UPDATE) and
`BulkJobIntegrationTest.concurrentManualAndBulkWritesNeverLoseAnUpdate`.

## Trade-offs

* The user who loses a conflict must reload and re-apply changes. The UI (`ConflictDialog`) offers "Reload latest"
  or "Keep editing"; there is no field-level merge.
* A no-op save still increments the version (simpler than diffing, and makes "save" an explicit event).

## When pessimistic locking would be preferable

Very high contention on the same rows with short, server-side operations (for example counters or stock levels),
where retries would waste more work than waiting.
