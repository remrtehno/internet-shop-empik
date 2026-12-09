# ADR-010: In-application data generator using PostgreSQL COPY

Status: accepted

## Context

The application must be demonstrable right after `docker compose up --build`, and performance must be measured on
200,000 products with about 4 million attribute values. Generation must be reproducible, must not run on every
start, and must never destroy data unless explicitly requested.

## Decision

* `infrastructure.generator.CatalogDataGenerator`, started by `DataGeneratorRunner` (an `ApplicationRunner`) only when
  `catalog.generator.enabled=true`. Profiles `small` (5,000 products) and `full` (200,000 products, 500 categories,
  300 attributes, 50,000-value dictionary, about 3.9 million values).
* Fixed seed (`catalog.generator.seed`) and fixed reference timestamp, so the same seed produces the same data
  (verified by `DataGeneratorIntegrationTest.ifEmptyModeNeverTouchesAnExistingCatalogAndResetIsDeterministic`).
* Modes: `if-empty` (default, used by Compose: generate only if there are no categories and no products) and `reset`
  (explicit: truncates all catalog tables first). `scripts/generate-data.sh` asks for confirmation before `reset`.
* Metadata via JDBC batches with explicit ids; dictionary values, products and values via the pgjdbc `CopyManager`,
  committed every 10,000 products; identity sequences are moved past the explicit ids; then `ANALYZE`.
* The generator re-checks the ACTIVE invariant with SQL at the end and fails if any violation exists.

## Reasoning

* `COPY` loads the full dataset in about 100 s with all indexes and constraints in place, so the generated data
  passes the same constraints as application writes.
* Living inside the backend reuses configuration, the schema version (Flyway runs first) and the deployment image;
  no separate tool to install.
* Readiness turns UP only after the runner finished, so Compose starts the frontend against a seeded backend.

## Trade-offs

* Generated values bypass `ProductValidator`; correctness is ensured by construction, by the SQL invariant check and
  by `DataGeneratorIntegrationTest.generatedActiveProductsPassApplicationValidationWhenSavedUnchanged`.
* Chunked commits mean an interrupted full load leaves a partial catalog; `if-empty` would then skip, so the
  documented recovery is `reset`.

## When another approach becomes preferable

Loading real customer data (an import pipeline with validation and error reports), or datasets so large that indexes
should be dropped and rebuilt around the load.
