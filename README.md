# Product Catalog (PIM)

An internal Product Information Management application for catalog employees: browse, search and filter a large
product catalog, edit products with forms generated from category-specific attribute definitions, and update many
products at once with asynchronous bulk jobs, without losing concurrent edits and without ever storing an
incomplete ACTIVE product.

![Product list](docs/images/product-list.png)

## Contents

- [Overview](#overview)
- [Getting started](#getting-started)
- [Architecture](#architecture)
- [Architectural decisions and alternatives](#architectural-decisions-and-alternatives)
- [Business decisions](#business-decisions)
- [Simplifications and future improvements](#simplifications-and-future-improvements)
- [AI usage](#ai-usage)
- Further documents: [REST contract and architecture](docs/ARCHITECTURE.md),
  [decision records](docs/decisions/), [performance measurements](docs/PERFORMANCE.md),
  [frontend notes](docs/FRONTEND_NOTES.md), [implementation guide and Q&A](docs/GUIDE.md),
  [AI development log](docs/AI_USAGE.md), [implementation plan](docs/IMPLEMENTATION_PLAN.md)

## Overview

### Business context

Products belong to a category in a hierarchy (up to 6 levels in the generated data). Categories define attributes;
child categories inherit the attributes of all their ancestors. Attributes are typed (text, number, boolean, or a
value from a dictionary such as "Publisher"), may accept several values, and may be required. A product is either
**DRAFT** (work in progress, may be incomplete) or **ACTIVE** (must have every required attribute of its category).
Dictionaries can be large (50,000 publishers) and employees can add missing values while editing.

### Features

- **Product list**: case-insensitive search by name (digits also match an EAN prefix), filter by category including
  all subcategories, by status and by a dictionary attribute value; sort by name or modification date; pagination;
  completeness indicator per row ("3/4 required attributes"); all list state is in the URL (reload/share/back).
- **Product editor**: create and edit; fields generated from the category's effective attributes with required and
  inherited markers; dictionary autocomplete with server-side search; create dictionary values in place (duplicates
  are detected case-insensitively); category change with a confirmation of values that will be discarded;
  field-level validation errors from the server; version conflict dialog; unsaved-changes guard.
- **Bulk update**: select products explicitly or "all N products matching the filters", set or clear one attribute,
  follow progress, and inspect per-product results (updated, skipped, conflict, failed).
- **Data generator**: reproducible small (demo) and full (200,000 products, about 3.9 million values) datasets.

![Product editor](docs/images/product-editor.png)

### Technology stack

| Area | Technologies |
|---|---|
| Backend | Java 21, Spring Boot 4.2 (Web MVC, Data JPA, JDBC, Validation, Actuator), Hibernate 7, Jackson 3, Maven Wrapper |
| Database | PostgreSQL 16, Flyway migrations, `pg_trgm` |
| Frontend | React 19, TypeScript 5.9 (strict), Vite 7, MUI 7, React Router 7, TanStack Query 5, React Hook Form 7 |
| Tests | JUnit 6, Mockito, AssertJ, Testcontainers 2 (real PostgreSQL), Vitest 3.2 + Testing Library, Playwright |
| Runtime | Docker Compose: `postgres`, `backend`, `frontend` (nginx serving the SPA and proxying `/api`) |

Spring Boot 4.2 was chosen because Spring Initializr no longer offers 3.x; the code compiles with `--release 21` and
the images run on Temurin 21 ([ADR-011](docs/decisions/ADR-011-spring-boot-4-and-java-21.md)).

## Getting started

### Prerequisites

- Docker with Docker Compose v2 (tested with Docker Engine 29 on colima). BuildKit is not required.
- For local development without Docker images: JDK 21 or newer, Node.js 22 with npm.
- Free host ports 3080, 8080 and 5432 (override with `FRONTEND_HOST_PORT`, `BACKEND_HOST_PORT`,
  `POSTGRES_HOST_PORT`).

### Start everything

```bash
docker compose up --build
```

The first start builds the images, starts PostgreSQL, runs the Flyway migrations, seeds the **small** dataset
(5,000 products; takes about 2 seconds) and then reports the backend healthy. Later starts keep the existing data
(the seed runs only when the catalog is empty).

| URL | What |
|---|---|
| <http://localhost:3080> | Web application |
| <http://localhost:8080/api/products> | REST API (also reachable through the frontend at `http://localhost:3080/api/...`) |
| <http://localhost:8080/actuator/health> | Backend health (`/readiness` turns UP after seeding) |

Stop with `docker compose down`; add `-v` to also delete the database volume.

### Database configuration

| Variable | Default | Used by |
|---|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | `catalog` / `catalog` / `catalog` | Compose (`postgres`, passed to `backend`) |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/catalog`, `catalog`, `catalog` | backend (`application.yml`) |
| `DB_POOL_SIZE` | `10` | backend |

The defaults are local development credentials only; override them through the environment or an untracked `.env`
file (`.env` is git-ignored).

### Data generation

```bash
scripts/generate-data.sh small            # regenerate the demo dataset
scripts/generate-data.sh full             # 200,000 products, ~3.9M values (about 100 s)
scripts/generate-data.sh full --if-empty  # only if the catalog is empty
```

The script deletes **all** catalog data (including bulk jobs) unless `--if-empty` is given, and asks for
confirmation (`CONFIRM=yes` skips the prompt). It runs the generator in a one-off backend container
(`docker compose run`), then restarts the stack. Generator settings (`application.yml`, `catalog.generator.*`):
`GENERATOR_ENABLED`, `GENERATOR_PROFILE` (`small`/`full`), `GENERATOR_MODE` (`if-empty`/`reset`),
`GENERATOR_SEED` (default `20261208`), `GENERATOR_EXIT`.

Check the core invariant at any time:

```bash
docker compose exec -T postgres psql -U catalog -d catalog < scripts/sql/verify-invariant.sql
```

### Development

Backend (needs a PostgreSQL, e.g. `docker compose up -d postgres`):

```bash
cd backend
./mvnw spring-boot:run                                     # http://localhost:8080
./mvnw spring-boot:run -Dspring-boot.run.arguments="--catalog.generator.enabled=true"   # with demo seed
```

Frontend:

```bash
cd frontend
npm ci
npm run dev        # http://localhost:5173, proxies /api to http://localhost:8080
npm run build      # strict type check + production bundle
```

### Tests

```bash
cd backend && ./mvnw test        # 116 tests: 39 unit + 27 controller (@WebMvcTest) + 50 integration (PostgreSQL Testcontainers)
cd frontend && npm test          # 30 Vitest component/unit tests
cd frontend && npx playwright install chromium && npm run test:e2e   # 6 end-to-end scenarios
```

All backend test categories (unit, controller, and integration) run via `./mvnw test` (and `./mvnw verify`).

| Layer | Scope & Covered Scenarios |
|---|---|
| **Backend unit** (39 tests) | Domain rules without Spring/DB: `ProductValidatorTest` (ACTIVE invariant, required attributes, cardinality, `false`/`0`/blank handling), `EanValidatorTest`, `AttributeValueParserTest`, `EffectiveAttributesTest` (category inheritance & required precedence), `BulkBatchProcessorTest` (batch rollback & item-by-item fallback with Mockito). |
| **Backend controller** (27 tests) | `@WebMvcTest` + `MockMvc` HTTP slice tests for all 5 REST controllers (`ProductControllerTest`, `CategoryControllerTest`, `AttributeControllerTest`, `DictionaryControllerTest`, `BulkJobControllerTest`) plus `GlobalExceptionHandlerTest`: status codes, query/path binding, JSON serialization/deserialization, filter/sort/paging validation, 404/409/422/500 RFC 9457 `ProblemDetail` mapping. |
| **Backend integration** (50 tests) | `@SpringBootTest` + `MockMvc` against real PostgreSQL via Testcontainers: `ProductApiIntegrationTest` (CRUD, ACTIVE invariant, category changes, transaction rollback & DB state checks), `ProductListIntegrationTest` (recursive category filter, search, dictionary filter, deterministic sort/pagination, completeness), `ProductConcurrencyIntegrationTest` (real concurrent writers, optimistic locking, attribute-only version bumps, lock ordering), `CategoryInheritanceIntegrationTest`, `AttributeIntegrationTest`, `DictionaryIntegrationTest` (case/whitespace uniqueness, 12-thread concurrent creation, autocomplete ranking), `BulkJobIntegrationTest` (IDS/FILTER snapshots, partial failures, conflicts, concurrent manual vs bulk writes, counter/DB consistency, restart resume), `DataGeneratorIntegrationTest`. |
| **Frontend** (30 + 6 tests) | Vitest + React Testing Library (URL filter state, dynamic form fields, dictionary search/creation, validation errors, conflict dialog, bulk selection/polling) + Playwright E2E against the running stack. |

The Playwright suite runs against `E2E_BASE_URL` (default `http://localhost:3080`, i.e. the Compose stack) and
creates its own uniquely named products, so it works with generated data.

With colima, Testcontainers may need the socket settings used during development:

```bash
export DOCKER_HOST=unix://$HOME/.colima/default/docker.sock
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
export TESTCONTAINERS_RYUK_DISABLED=true
```

Performance scripts: `scripts/perf/explain.sql`, `scripts/perf/measure-api.sh`, `scripts/perf/measure-bulk.sh`
(see [PERFORMANCE.md](docs/PERFORMANCE.md)).

## Architecture

### Single Spring Boot application (layered packages)

One Spring Boot application (single Maven module), one PostgreSQL database, one React SPA. No broker, cache, search
engine, or multi-module build ceremony.

```mermaid
flowchart LR
  user[Catalog employee<br/>browser] -->|HTTP :3080| fe[frontend<br/>nginx + React SPA]
  fe -->|/api/* reverse proxy| be[backend<br/>Spring Boot :8080]
  be -->|JPA for single-product writes<br/>JdbcTemplate for reads and batches| db[(PostgreSQL 16<br/>Flyway schema)]
  subgraph be_inner[backend process]
    api[REST controllers] --> svc[services + ProductValidator]
    worker[bulk worker<br/>1 scheduler thread] --> svc
  end
```

### Backend package organization

Traditional layered Spring Boot layout under `com.catalog` (`backend/src/main/java/com/catalog`), with
`CatalogBackendApplication` at the root package so component scanning, JPA entity scanning, and repository
registration work automatically. Rather than introducing separate Maven modules, ports/adapters, or
single-implementation service interfaces, classes are organized by architectural layer:

| Package | Responsibility |
|---|---|
| `controller` | REST controllers (`ProductController`, `CategoryController`, `AttributeController`, `DictionaryController`, `BulkJobController`). |
| `service` | Application services, domain validators, assemblers, and bulk processing (`ProductCommandService`, `ProductQueryService`, `ProductValidator`, `CategoryService`, `DictionaryService`, `BulkJobService`, `BulkJobRunner`, `BulkJobWorker`, `BulkBatchProcessor`). |
| `repository` | JPA and JDBC repositories plus shared filter SQL (`ProductRepository`, `ProductListRepository`, `ProductValueJdbcRepository`, `ProductFilterSql`, `CategoryRepository`, `AttributeRepository`, `DictionaryValueRepository`, `BulkJobRepository`). |
| `model` | JPA entities (`ProductEntity`, `ProductAttributeValueEntity`), domain models, enums, value objects, and query criteria (`EffectiveAttributes`, `AttributeValue`, `Completeness`, `ProductFilter`, `ProductSort`, `PageParams`, `BulkItemOutcome`). |
| `dto` | HTTP request and response DTOs (`ProductRequest`, `ProductDetailsResponse`, `ProductListItem`, `CategoryResponse`, `AttributeResponse`, `DictionaryValuePage`, `BulkJobRequest`, `BulkJobResponse`, `PageResponse`). |
| `exception` | Error model and RFC 9457 `ProblemDetail` mapping (`ApiException`, `FieldViolation`, `ViolationCodes`, `GlobalExceptionHandler`). |
| `config` | Spring configuration (`ClockConfig`, `SchedulingConfig`). |
| `generator` | Reproducible catalog data generator (`CatalogDataGenerator`, `DataGeneratorRunner`, `DatasetProfile`, `GeneratorProperties`). |

Dependencies flow downward through the layers: `controller` → `service` → `repository` → `model`; `dto` and
`exception` are shared across web and service boundaries.

### Frontend architecture

Feature-based (`frontend/src`): `app/` (shell, router, QueryClient, theme), `features/product-list`,
`features/product-editor`, `features/bulk-update`, `entities/{product,category,attribute,dictionary}` (types, API
hooks, reusable fields), `shared/` (HTTP client with ProblemDetail parsing, components, hooks, utils). State: URL for
list filters, TanStack Query for server state and polling, React Hook Form for the editor
([ADR-009](docs/decisions/ADR-009-frontend-state.md), [frontend notes](docs/FRONTEND_NOTES.md)).

### Database model

```mermaid
erDiagram
  CATEGORY ||--o{ CATEGORY : "parent_id"
  CATEGORY ||--o{ CATEGORY_ATTRIBUTE : defines
  ATTRIBUTE ||--o{ CATEGORY_ATTRIBUTE : "assigned in"
  DICTIONARY ||--o{ ATTRIBUTE : "values of (DICTIONARY type)"
  DICTIONARY ||--o{ DICTIONARY_VALUE : contains
  CATEGORY ||--o{ PRODUCT : classifies
  PRODUCT ||--o{ PRODUCT_ATTRIBUTE_VALUE : has
  ATTRIBUTE ||--o{ PRODUCT_ATTRIBUTE_VALUE : "value of"
  DICTIONARY_VALUE ||--o{ PRODUCT_ATTRIBUTE_VALUE : "referenced by"
  BULK_JOB ||--o{ BULK_JOB_ITEM : "snapshot of targets"
  PRODUCT {
    bigint id PK
    varchar ean UK
    varchar name
    bigint category_id FK
    varchar status
    timestamptz updated_at
    bigint version
  }
  PRODUCT_ATTRIBUTE_VALUE {
    bigint product_id FK
    bigint attribute_id FK
    text text_value
    numeric number_value
    boolean boolean_value
    bigint dictionary_value_id FK
  }
  DICTIONARY_VALUE {
    bigint dictionary_id FK
    varchar value
    varchar normalized_value "generated lower(value), unique per dictionary"
  }
```

Migrations: `V1__catalog_metadata.sql` (categories, attributes, dictionaries), `V2__products.sql` (products, typed
values, indexes), `V3__bulk_jobs.sql` (jobs and items). Key constraints: exactly one typed value per value row,
`(type = 'DICTIONARY') = (dictionary_id IS NOT NULL)`, unique EAN, unique normalized dictionary value. Rules that
span tables (applicability, type match, dictionary membership, ACTIVE completeness) are enforced by
`ProductValidator` on every write path.

### REST API

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/products` | List: `search`, `categoryId`, `status`, `attributeId` + `dictionaryValueId`, `sort`, `page`, `size` |
| GET | `/api/products/{id}` | Details with typed values, dictionary labels, version, completeness |
| POST / PUT | `/api/products`, `/api/products/{id}` | Create (201) / full update with `version` (200) |
| GET | `/api/categories`, `/api/categories/{id}/attributes` | Tree with paths; effective inherited attributes |
| GET | `/api/attributes?type=DICTIONARY` | Attribute definitions (filters, bulk dialog) |
| GET / POST | `/api/dictionaries/{id}/values` | Search (`query`, `page`, `size`) or resolve (`ids`); create (201 / 409 with `existingValue`) |
| POST | `/api/bulk-jobs` | Create job (202) for IDS or FILTER selection |
| GET | `/api/bulk-jobs/{id}`, `/api/bulk-jobs/{id}/items` | Progress; per-product results (`outcome=PROBLEMS`, paginated) |

Errors are `application/problem+json` with a machine-readable `code`, optional `errors[]`
(`field`, `attributeId`, `code`, `message`), `currentVersion` for version conflicts and `existingValue` for duplicate
dictionary values: 400 malformed request, 404 not found, 409 version/uniqueness conflict, 422 business validation.
Database details and stack traces are never returned. Full contract: [ARCHITECTURE.md §4](docs/ARCHITECTURE.md).

### Transaction boundaries

| Operation | Transaction | Concurrency control |
|---|---|---|
| Create / update product | One `@Transactional` call in `ProductCommandService` | Product row locked `FOR UPDATE`, client version check, then JPA `@Version` guarded `UPDATE`; flushed inside the method |
| Create dictionary value | No surrounding transaction: one autocommitted `INSERT ... ON CONFLICT DO NOTHING` (+ lookup of the existing row on conflict) | Unique `(dictionary_id, normalized_value)` |
| Create bulk job | One transaction: job row + `INSERT ... SELECT` snapshot | — |
| Bulk batch (≤ 250 products) | One `TransactionTemplate` transaction: values, versions, item outcomes, counters | `FOR UPDATE` in id order + guarded `UPDATE ... WHERE version = expected` |

### Product update sequence

```mermaid
sequenceDiagram
  participant UI as Editor (React)
  participant C as ProductController
  participant S as ProductCommandService
  participant V as ProductValidator
  participant DB as PostgreSQL
  UI->>C: PUT /api/products/42 {version: 4, attributes...}
  C->>S: update(42, request)  [@Transactional]
  S->>DB: load product FOR UPDATE (waits for a running bulk batch)
  alt request.version != current version
    S-->>UI: 409 VERSION_CONFLICT (currentVersion)
  end
  S->>DB: effective attributes of the (new) category (recursive CTE)
  S->>V: validate complete resulting state (type, cardinality, dictionary, ACTIVE invariant)
  alt violations
    S-->>UI: 422 VALIDATION_FAILED errors[]
  end
  S->>DB: flush: value row changes + UPDATE product SET version=5 ... WHERE id=42 AND version=4
  alt 0 rows updated (defensive; cannot happen while the row lock is held)
    S-->>UI: 409 VERSION_CONFLICT
  else
    S-->>UI: 200 product details (version 5)
  end
```

### Bulk processing flow

```mermaid
flowchart TD
  A[POST /api/bulk-jobs] --> B{attribute + values valid?}
  B -- no --> E[422]
  B -- yes --> C[one transaction: insert bulk_job<br/>snapshot ids + versions into bulk_job_item]
  C --> D[202 Accepted, UI polls GET /api/bulk-jobs/id]
  W[worker: poll every 1 s] --> F[claim oldest PENDING job<br/>FOR UPDATE SKIP LOCKED]
  F --> G[next 250 PENDING items]
  G --> H[transaction: lock products FOR UPDATE<br/>check version / applicability / validate]
  H --> I[write values, bump versions,<br/>record outcomes + counters]
  I --> G
  G -- none left --> J[COMPLETED]
  H -- unexpected error --> K[retry the batch item by item]
  R[backend restart] --> L[RUNNING jobs back to PENDING<br/>resume remaining items]
```

## Architectural decisions and alternatives

Each decision has a record in [`docs/decisions`](docs/decisions/) with more detail.

**Single Spring Boot application (layered packages) vs multi-module / microservices** ([ADR-001](docs/decisions/ADR-001-modular-monolith.md)).
*Context*: one small team, one data model with invariants spanning categories, attributes, dictionaries and products.
*Choice*: one Spring Boot application in a single Maven module with traditional layered packages (`controller`,
`service`, `repository`, `model`, `dto`, `exception`, `config`, `generator`) and no artificial module enforcement or
single-implementation interfaces. *Reasoning*: the ACTIVE invariant is enforced in one database transaction; one
deployable and idiomatic Spring Boot layers keep setup, navigation, and testing straightforward. *Trade-offs*:
domain areas share a schema and JVM; the bulk worker shares the web process. *Alternative preferable when*:
independent teams need enforced module contracts, separate releases, or independent scaling.

**PostgreSQL vs document storage** ([ADR-002](docs/decisions/ADR-002-typed-eav-in-postgresql.md)).
*Context*: runtime-defined attributes, references to dictionaries, transactional invariants. *Choice*: PostgreSQL.
*Reasoning*: foreign keys, transactions, recursive CTEs, trigram indexes, `COPY`, `SKIP LOCKED` are all used.
*Trade-offs*: more rows and joins than a document per product. *Alternative preferable when*: heterogeneous,
read-mostly content without cross-document invariants.

**Typed EAV vs JSONB** ([ADR-002](docs/decisions/ADR-002-typed-eav-in-postgresql.md)).
*Choice*: one row per value with `text_value` / `number_value` / `boolean_value` / `dictionary_value_id` and a CHECK
that exactly one is set. *Reasoning*: dictionary values are real foreign keys; the dictionary filter is an index-only
scan; numbers compare as numbers; bulk updates are set-based. *Trade-offs*: about 20 rows per product (552 MB for
3.9M values); cross-table rules live in `ProductValidator`. *JSONB preferable when*: attributes are mostly free text
that is neither referenced nor filtered.

**Adjacency list vs closure table / materialized path** ([ADR-003](docs/decisions/ADR-003-category-adjacency-list.md)).
*Choice*: `parent_id` + recursive CTEs with a depth guard. *Reasoning*: 500 categories; recursion costs well under a
millisecond; moves are one-row updates. *Trade-offs*: recursive SQL repeated in a few repository methods.
*Alternatives preferable when*: tens of thousands of categories or hot-path subtree queries (closure table), large
nearly static trees (materialized path / `ltree`).

**Optimistic vs pessimistic locking** ([ADR-004](docs/decisions/ADR-004-optimistic-locking.md)).
*Choice*: `product.version` exposed in the API, checked explicitly and enforced by a guarded `UPDATE`; every
mutation, including attribute-only changes and bulk updates, increments it. *Reasoning*: long human edits, rare
conflicts, no locks across HTTP requests. *Trade-offs*: the losing user reloads and re-applies changes (no merge).
*Pessimistic preferable when*: high contention with short server-side operations.

**Offset vs keyset pagination** ([ADR-007](docs/decisions/ADR-007-offset-pagination.md)).
*Choice*: offset with allowlisted sort + `id` tiebreaker, `page ≤ 10,000`, `size ≤ 100`. *Reasoning*: page numbers,
total counts and URL state; the last page of 200,000 products takes 90 ms. *Trade-offs*: cost grows with offset; a
count per request. *Keyset preferable when*: millions of rows, infinite scroll, or API clients iterating everything.

**Server-side autocomplete** ([ADR-008](docs/decisions/ADR-008-server-side-autocomplete.md)).
*Choice*: paginated search (20 per page, prefix matches first) with a trigram index; generated `normalized_value`
with a unique constraint; `ON CONFLICT DO NOTHING` creation. *Reasoning*: 50,000 values must not be sent to the
browser; the database arbitrates duplicates. *Trade-offs*: terms under three characters scan (6.8 ms on 50k);
`lower()` is not full Unicode folding. *Alternative preferable when*: fuzzy search or millions of values (search
engine), or tiny static dictionaries (load once on the client).

**Database-backed bulk processing vs a message broker** ([ADR-005](docs/decisions/ADR-005-database-backed-bulk-jobs.md)).
*Choice*: jobs and per-product items in PostgreSQL, snapshot at creation, one worker thread, batches of 250 in
explicit transactions, restart recovery. *Reasoning*: progress and results are durable and consistent with product
changes; no extra infrastructure; about 5,000 products/s measured. *Trade-offs*: jobs run sequentially; recovery
assumes one backend instance. *Broker preferable when*: many job types or producers, high volume, independently
scaled workers.

**Computed completeness vs stored counters** ([ADR-006](docs/decisions/ADR-006-computed-completeness.md)).
*Choice*: computed for the current page only, in one query. *Reasoning*: always consistent with category changes;
1.1 ms per page. *Trade-offs*: cannot filter or sort by completeness. *Counters preferable when*: completeness must
be filterable, sortable or reported on.

**TanStack Query vs Redux** ([ADR-009](docs/decisions/ADR-009-frontend-state.md)).
*Choice*: TanStack Query for server state, React Hook Form for the editor, local state for the rest. *Reasoning*:
nearly all state is server data (caching, invalidation, polling) or navigation state. *Trade-offs*: correctness
relies on query invalidation. *Redux preferable when*: complex client-only state shared across screens (offline,
undo, drafts).

**URL-based filter state** ([ADR-009](docs/decisions/ADR-009-frontend-state.md)).
*Choice*: search, filters, sort and pagination live in the query string, sanitized on read and rewritten to a
canonical form. *Reasoning*: reload, back/forward and shareable links for free. *Trade-offs*: defensive parsing of
hand-edited URLs; selection is not in the URL (it is cleared when filters change). *Alternative preferable when*:
state is sensitive or too large for a URL (then server-side saved views).

## Business decisions

- **Category inheritance policy.** A category's effective attributes are the union of attributes assigned to it and
  to all ancestors. An attribute assigned on several levels appears once. The API marks it `inherited` when it is not
  assigned directly to the category (`EffectiveAttributes`, `CategoryInheritanceIntegrationTest`).
- **Required attribute resolution.** An attribute is required if **any** assignment on the ancestor path marks it
  required: a subcategory can make an inherited optional attribute required, but cannot make an inherited required
  attribute optional (`EffectiveAttributesTest.attributeDefinedSeveralTimesAlongThePathIsResolvedOnceAndRequiredIfAnyDefinitionIsRequired`).
- **Category change behavior.** When a product moves to another category, values of attributes that also apply to
  the new category are kept, values of attributes that no longer apply are removed by the server, and the resulting
  state is validated. The editor shows the values that will be discarded and asks for confirmation first. An ACTIVE
  product that would miss required attributes of the new category is rejected (422) unless the same request sets it
  to DRAFT. If the category does not change, sending an attribute that does not apply is a 422.
- **ACTIVE product invariant.** An ACTIVE product has at least one populated value for every effective required
  attribute. `false` and `0` are populated; blank text and empty lists are not. Type, cardinality and dictionary
  membership rules apply to DRAFT products too. The single `ProductValidator` checks the complete resulting state on
  create, update, category change and every bulk item, inside the write transaction; together with the version guard
  this also holds under concurrency
  (`ProductConcurrencyIntegrationTest.activeInvariantHoldsWhenActivationRacesWithRemovalOfARequiredValue`). There is
  no API that changes category attribute assignments, so metadata changes cannot break existing ACTIVE products
  through the application; `scripts/sql/verify-invariant.sql` detects violations caused by direct SQL.
- **Dictionary normalization.** Values are trimmed; uniqueness ignores case (`Penguin`, `penguin`, ` Penguin `
  are the same value). The database enforces it; a duplicate returns 409 with the existing value, which the editor
  selects automatically.
- **Bulk selection snapshot semantics.** The set of target products (and their versions) is fixed when the job is
  created. Products that start or stop matching the filters later are not added or removed; products changed by
  someone else after creation are reported as CONFLICT instead of being overwritten.
- **Multivalued replacement semantics.** A bulk update replaces the attribute's whole value collection; an empty
  list clears it. A product PUT replaces the complete attribute state of the product.
- **Concurrency conflict handling.** A stale save returns 409 `VERSION_CONFLICT` with the current version; the
  editor offers "Reload latest" (discard local edits) or "Keep editing". There is no automatic merge.
- **Partial bulk success.** Each product succeeds or fails on its own: UPDATED, SKIPPED (attribute not applicable
  to the product's category, or the result would violate a rule such as clearing a required attribute of an ACTIVE
  product), CONFLICT, or FAILED (product no longer exists, unexpected error). Results are listed per product.
- **Interrupted job behavior.** Every batch commits its product changes together with the item outcomes and job
  counters. After a restart, jobs left RUNNING are re-queued and continue with their remaining PENDING items;
  finished items are not processed twice (`BulkJobIntegrationTest.interruptedJobIsResumedFromItsRemainingPendingItems`).

## Simplifications and future improvements

**Intentionally omitted**

- Authentication, authorization and an audit trail of who changed what.
- Administration of categories, attributes and dictionaries (they come from the generator or SQL); deleting
  products or dictionary values.
- Version history, field-level merge of concurrent edits, scheduled or cancellable bulk jobs.

**Known technical limitations**

- Offset pagination and an exact count per list request (linear in matching rows; see
  [PERFORMANCE.md](docs/PERFORMANCE.md)).
- Bulk jobs run one at a time on one worker thread; restart recovery assumes a single backend instance (multiple
  instances would need a lease/heartbeat column).
- Search is substring matching (`ILIKE` with trigram indexes): no relevance ranking, stemming or typo tolerance.
  Case-insensitivity uses `lower()`, not full Unicode case folding or accent folding.
- The API accepts numbers with up to 20 significant digits (14 integer + 6 fraction), but the UI handles them as
  JavaScript doubles (about 15–17 digits). Saving such a product through the UI rounds those values; numbers as JSON
  strings or a lower backend limit would fix it.
- Dictionary values are trimmed with Java `strip()` (Unicode whitespace) but a leading non-breaking space is not
  whitespace for Java, so `"\u00a0Penguin"` is a distinct value from `"Penguin"`.
- "Select all matching" (FILTER) has no size cap: an empty filter snapshots the whole catalog in the request
  transaction (measured 0.7 s for 140,000 products).
- `npm audit` reports advisories in dev-only dependencies of Vitest 3.2 (fixed in Vitest 5); nothing ships in the
  bundle.

**Not verified**

- Behaviour with several backend instances, sustained concurrent users, and browsers other than Chromium.
- Accessibility beyond what the component tests and role/label-based Playwright selectors exercise (no screen-reader
  or automated accessibility audit was run).
- Performance numbers come from a single developer machine with a warm cache (see PERFORMANCE.md for the setup).

**Production readiness**

Missing for production: authentication and roles, TLS, secrets management (the Compose credentials are local
defaults), metrics and tracing beyond Actuator health, backups, database connection limits tuned to load, and a
multi-instance-safe bulk worker.

**With more time**

Keyset pagination or estimated counts for very large result sets; a lease-based bulk worker; job cancellation;
category/attribute administration with impact analysis (how many ACTIVE products a new required attribute would
invalidate); audit history; saved filters.

## AI usage

This project was implemented with an AI coding agent (Claude, running in Cursor), as the assignment permits. The
agent read the specification, wrote the plan and architecture documents, generated all backend, frontend, test,
script and documentation code, ran the builds, tests, Docker Compose and the performance measurements, and debugged
the failures it found. The frontend was built by a separate agent instance working against the REST contract in
`docs/ARCHITECTURE.md`; integration and end-to-end verification were done afterwards against the real stack. A
separate review agent was used for the final code review.

All results stated in this repository (test counts, timings, query plans) come from commands that were actually run
during development. No claim is made that a human manually reviewed or verified the code. Details, including issues
found and corrected along the way, are in [docs/AI_USAGE.md](docs/AI_USAGE.md).
