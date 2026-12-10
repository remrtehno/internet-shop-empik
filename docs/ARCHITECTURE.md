# Architecture Overview

This document describes the structure of the Product Information Management (PIM)
application and is the **source of truth for the REST contract** shared by the backend
and the frontend. Decision records live in [`docs/decisions`](decisions/).

## 1. High-level shape

A **single Spring Boot application** (single Maven module) organized in traditional
layered packages, one PostgreSQL database, one React single-page application served by
nginx. No message brokers, caches, search engines, or multi-module build ceremony.

```mermaid
flowchart LR
  user[Catalog employee<br/>browser] -->|HTTP :3080| fe[frontend container<br/>nginx + React SPA]
  fe -->|/api/* reverse proxy| be[backend container<br/>Spring Boot :8080]
  be -->|JPA / JdbcTemplate| db[(PostgreSQL 16<br/>Flyway-managed schema)]
  be -->|bounded worker thread| be
```

### Backend package organization (layered under `com.catalog`)

| Package | Responsibility |
|---|---|
| `controller` | REST controllers (`ProductController`, `CategoryController`, `AttributeController`, `DictionaryController`, `BulkJobController`). |
| `service` | Transactional services, domain validators (`ProductValidator`, `EanValidator`, `AttributeValueParser`), assemblers, and asynchronous bulk job processing (`BulkJobService`, `BulkJobRunner`, `BulkJobWorker`, `BulkBatchProcessor`). |
| `repository` | JPA and JDBC repositories (`ProductRepository`, `ProductListRepository`, `ProductValueJdbcRepository`, `CategoryRepository`, `AttributeRepository`, `DictionaryValueRepository`, `BulkJobRepository`) and shared `ProductFilterSql`. |
| `model` | JPA entities (`ProductEntity`, `ProductAttributeValueEntity`), domain models, enums, value objects, and query criteria (`EffectiveAttributes`, `AttributeValue`, `Completeness`, `ProductFilter`, `ProductSort`, `PageParams`, `BulkItemOutcome`). |
| `dto` | Request and response payloads (`ProductRequest`, `ProductDetailsResponse`, `ProductListItem`, `CategoryResponse`, `AttributeResponse`, `DictionaryValuePage`, `BulkJobRequest`, `BulkJobResponse`, `PageResponse`). |
| `exception` | Error model (`ApiException`, `FieldViolation`, `ViolationCodes`) and `GlobalExceptionHandler` (RFC 9457 `ProblemDetail`). |
| `config` | Clock and scheduling configuration (`ClockConfig`, `SchedulingConfig`). |
| `generator` | Reproducible data generator (`CatalogDataGenerator`, `DataGeneratorRunner`, `DatasetProfile`, `GeneratorProperties`). |

Dependency direction: `controller` → `service` → `repository` → `model`; `dto` and
`exception` are shared across web and service layers. `CatalogBackendApplication` lives
at the root `com.catalog` package for automatic component, entity, and repository scanning.

### Read/write separation (without CQRS)

* **Writes** of single products go through JPA entities (`ProductEntity`,
  `ProductAttributeValueEntity`) with `@Version` optimistic locking inside
  `@Transactional` service methods (`ProductCommandService`).
* **Complex reads** (product list with filters, completeness, category paths, recursive
  CTEs, dictionary search) use `NamedParameterJdbcTemplate` with SQL projections.
* **Batch writes** (bulk jobs, data generator) use JDBC batching / PostgreSQL `COPY` /
  `INSERT ... SELECT`.

## 2. Database model

```mermaid
erDiagram
  CATEGORY ||--o{ CATEGORY : "parent_id"
  CATEGORY ||--o{ CATEGORY_ATTRIBUTE : defines
  ATTRIBUTE ||--o{ CATEGORY_ATTRIBUTE : "assigned in"
  DICTIONARY ||--o{ ATTRIBUTE : "typed by (DICTIONARY only)"
  DICTIONARY ||--o{ DICTIONARY_VALUE : contains
  CATEGORY ||--o{ PRODUCT : classifies
  PRODUCT ||--o{ PRODUCT_ATTRIBUTE_VALUE : has
  ATTRIBUTE ||--o{ PRODUCT_ATTRIBUTE_VALUE : "value of"
  DICTIONARY_VALUE ||--o{ PRODUCT_ATTRIBUTE_VALUE : "referenced by"
  BULK_JOB ||--o{ BULK_JOB_ITEM : snapshots
  CATEGORY { bigint id PK; varchar name; bigint parent_id FK }
  ATTRIBUTE { bigint id PK; varchar code UK; varchar name; varchar type; boolean multi_valued; bigint dictionary_id FK }
  CATEGORY_ATTRIBUTE { bigint category_id PK; bigint attribute_id PK; boolean required }
  DICTIONARY { bigint id PK; varchar name UK }
  DICTIONARY_VALUE { bigint id PK; bigint dictionary_id FK; varchar value; varchar normalized_value }
  PRODUCT { bigint id PK; varchar ean UK; varchar name; bigint category_id FK; varchar status; timestamptz updated_at; bigint version }
  PRODUCT_ATTRIBUTE_VALUE { bigint id PK; bigint product_id FK; bigint attribute_id FK; text text_value; numeric number_value; boolean boolean_value; bigint dictionary_value_id FK }
  BULK_JOB { bigint id PK; varchar status; bigint attribute_id; jsonb request_values; int total_count }
  BULK_JOB_ITEM { bigint job_id PK; bigint product_id PK; bigint expected_version; varchar status; varchar error_code }
```

Key constraints (see `backend/src/main/resources/db/migration`):

* `attribute`: `CHECK ((type = 'DICTIONARY') = (dictionary_id IS NOT NULL))`.
* `dictionary_value.value` is stored trimmed (`CHECK (value = btrim(value, ...))`; the service trims input) and
  `normalized_value` is a **generated column** `lower(value)`, unique per dictionary → `Penguin`, `penguin`,
  ` Penguin ` collide in the database.
* `product_attribute_value`: `CHECK (num_nonnulls(text_value, number_value,
  boolean_value, dictionary_value_id) = 1)` and blank text rejected by a CHECK.
* `product.ean` unique, stored as text: 8, 12, 13 or 14 digits (EAN-8, UPC-A, EAN-13, GTIN-14) with a valid GS1 check digit.

Cross-table rules (attribute applicability, value type vs attribute type, cardinality,
dictionary membership, ACTIVE completeness) are enforced by the transactional
application-level `ProductValidator` on **every** write path.

## 3. Business rules (summary)

* **Inheritance**: a category's effective attributes are the union of the attributes
  assigned to the category and all of its ancestors. An attribute assigned more than
  once along the path appears once; it is **required if any** assignment on the path is
  required.
* **ACTIVE invariant**: an ACTIVE product has at least one populated value for every
  effective required attribute. `false`, `0` are populated; blank text and empty lists
  are not. DRAFT products may be incomplete. Type/cardinality/dictionary checks apply to
  every status.
* **Category change**: values of attributes applicable to the new category are kept,
  values of attributes that no longer apply are removed (server-side), the resulting
  state is validated. ACTIVE products missing required attributes of the new category are
  rejected (422) unless the same request sets `status = DRAFT`.
* **Versioning**: every successful mutation (manual, attribute-only, bulk) increments
  `product.version` and sets `updated_at`. Stale writes → 409.

## 4. REST API contract

Base path `/api`. JSON everywhere. Timestamps are ISO-8601 UTC strings
(`2026-12-08T21:35:31.735123Z`). All ids are numbers.

### 4.1 Error format (all non-2xx responses)

`application/problem+json` (Spring `ProblemDetail`):

```json
{
  "type": "about:blank",
  "title": "Validation failed",
  "status": 422,
  "detail": "2 validation problems",
  "instance": "/api/products/15",
  "code": "VALIDATION_FAILED",
  "errors": [
    { "field": "attributes", "attributeId": 3, "code": "REQUIRED_ATTRIBUTE_MISSING", "message": "'Author' is required for ACTIVE products" },
    { "field": "ean", "attributeId": null, "code": "INVALID_EAN", "message": "EAN must have 8, 12, 13 or 14 digits and a valid check digit" }
  ]
}
```

| HTTP | `code` values |
|---|---|
| 400 | `MALFORMED_REQUEST`, `INVALID_PARAMETER` (bad query params, unknown sort field, bad JSON) |
| 404 | `PRODUCT_NOT_FOUND`, `CATEGORY_NOT_FOUND`, `DICTIONARY_NOT_FOUND`, `ATTRIBUTE_NOT_FOUND`, `BULK_JOB_NOT_FOUND`, `NOT_FOUND` |
| 409 | `VERSION_CONFLICT`, `EAN_ALREADY_EXISTS`, `DICTIONARY_VALUE_ALREADY_EXISTS`, `CONCURRENT_MODIFICATION` (lock timeout or deadlock; retry), `DATA_INTEGRITY_VIOLATION` (unmapped constraint) |
| 422 | `VALIDATION_FAILED` (with `errors[]`) |
| 500 | `INTERNAL_ERROR` (never contains SQL or stack traces) |

Field error codes inside `errors[]`: `REQUIRED`, `INVALID_EAN`, `INVALID_LENGTH`,
`REQUIRED_ATTRIBUTE_MISSING`, `ATTRIBUTE_NOT_APPLICABLE`, `INVALID_ATTRIBUTE_VALUE`,
`TOO_MANY_VALUES`, `INVALID_DICTIONARY_VALUE`, `DUPLICATE_ATTRIBUTE`, `UNKNOWN_CATEGORY`.
`field` names the request property (`name`, `ean`, `categoryId`, `status`, `version`,
`attributes`, `values`, `selection`); for attribute-related errors `field` is
`attributes` and `attributeId` identifies the attribute so the editor can attach the
message to the dynamic field.

`VERSION_CONFLICT` responses additionally contain `"currentVersion": <number>` when known.
`DICTIONARY_VALUE_ALREADY_EXISTS` responses contain
`"existingValue": { "id": 123, "value": "Penguin" }`.

### 4.2 Categories

`GET /api/categories` → all categories (bounded, ~500), flat, ordered by path:

```json
[ { "id": 1, "name": "Books", "parentId": null, "path": "Books", "depth": 0 },
  { "id": 7, "name": "Fantasy", "parentId": 3, "path": "Books / Fiction / Fantasy", "depth": 2 } ]
```

`GET /api/categories/{id}/attributes` → effective (inherited) attribute definitions:

```json
[ { "id": 1, "code": "author", "name": "Author", "type": "TEXT", "multiValued": true,
    "dictionaryId": null, "required": true, "inherited": true },
  { "id": 2, "code": "publisher", "name": "Publisher", "type": "DICTIONARY", "multiValued": false,
    "dictionaryId": 1, "required": false, "inherited": false } ]
```

Ordering: required first, then by name. `inherited` = not assigned directly to this category.

### 4.3 Attributes

`GET /api/attributes?type=DICTIONARY` (`type` optional) → all attribute definitions
(bounded, ~300), ordered by name:

```json
[ { "id": 2, "code": "publisher", "name": "Publisher", "type": "DICTIONARY", "multiValued": false, "dictionaryId": 1, "dictionaryName": "Publishers" } ]
```

### 4.4 Dictionaries

`GET /api/dictionaries/{id}/values?query=pen&page=0&size=20`
(`query` optional, case-insensitive; prefix matches ranked before substring matches;
`size` 1–100, default 20):

```json
{ "items": [ { "id": 101, "value": "Penguin" } ], "page": 0, "size": 20, "hasNext": true }
```

`GET /api/dictionaries/{id}/values?ids=101,102` → resolves specific ids (max 100) —
same envelope, `hasNext=false`, items in requested order, unknown ids omitted. Used by the
editor to display already-selected values.

`POST /api/dictionaries/{id}/values` body `{ "value": " Penguin " }` →
`201 Created` `{ "id": 50001, "value": "Penguin" }` (value stored trimmed).
Blank → 422. Duplicate (case-insensitive, trimmed) → 409
`DICTIONARY_VALUE_ALREADY_EXISTS` with `existingValue` so the client can select it.

### 4.5 Products

`GET /api/products` query parameters (all optional):

| Param | Meaning |
|---|---|
| `search` | Case-insensitive substring of name; if it consists only of digits it also matches EAN prefix. |
| `categoryId` | Category **and all descendants**. |
| `status` | `DRAFT` or `ACTIVE`. |
| `attributeId` + `dictionaryValueId` | Products having that dictionary value for that dictionary attribute (both required together). |
| `sort` | `name,asc` \| `name,desc` \| `updatedAt,asc` \| `updatedAt,desc` (default `updatedAt,desc`). Secondary key: `id` in the same direction. |
| `page` | 0-based, default 0, max 10000. |
| `size` | 1–100, default 25. |

```json
{ "items": [ {
    "id": 15, "name": "Sherlock Holmes", "ean": "9780140439076",
    "categoryId": 7, "categoryPath": "Books / Fiction / Crime",
    "status": "ACTIVE",
    "completeness": { "filled": 3, "total": 3 },
    "updatedAt": "2026-12-08T21:35:31.735123Z" } ],
  "page": 0, "size": 25, "totalElements": 1234, "totalPages": 50 }
```

`GET /api/products/{id}`:

```json
{ "id": 15, "name": "Sherlock Holmes", "ean": "9780140439076",
  "categoryId": 7, "categoryPath": "Books / Fiction / Crime",
  "status": "ACTIVE", "version": 4,
  "createdAt": "...", "updatedAt": "...",
  "completeness": { "filled": 3, "total": 3 },
  "attributes": [
    { "attributeId": 1, "values": ["Arthur Conan Doyle"] },
    { "attributeId": 2, "values": [101], "dictionaryValues": [ { "id": 101, "value": "Penguin" } ] },
    { "attributeId": 3, "values": [320] },
    { "attributeId": 4, "values": [false] } ] }
```

`values` element types per attribute type: TEXT → string, NUMBER → number,
BOOLEAN → boolean, DICTIONARY → dictionary value id (number). `dictionaryValues` is
present only for DICTIONARY attributes.

`POST /api/products` (→ 201 + product details) and `PUT /api/products/{id}`
(→ 200 + product details) share the request model:

```json
{ "name": "Sherlock Holmes", "ean": "9780140439076", "categoryId": 3,
  "status": "ACTIVE", "version": 4,
  "attributes": [ { "attributeId": 1, "values": ["Arthur Conan Doyle"] },
                  { "attributeId": 2, "values": [101] } ] }
```

* `version` is required for PUT (the version the client loaded), ignored for POST.
* `attributes` is the **complete** desired attribute state (PUT = full replacement).
  Attributes not listed end up with no values. Blank strings are ignored (= not
  populated); `values: []` = not populated.
* Single-valued attributes accept at most one value.
* If the category changes, values for attributes not applicable to the new category are
  dropped by the server; if the category does not change, such values → 422
  `ATTRIBUTE_NOT_APPLICABLE`.
* Stale `version` → 409 `VERSION_CONFLICT`.

### 4.6 Bulk jobs

`POST /api/bulk-jobs` → `202 Accepted` + `Location: /api/bulk-jobs/{id}` + job body.

```json
{ "selection": { "mode": "IDS", "productIds": [1001, 1002] },
  "attributeId": 2, "values": [101] }
```

```json
{ "selection": { "mode": "FILTER",
    "filters": { "search": "harry", "categoryId": 1, "status": "ACTIVE",
                 "attributeId": 5, "dictionaryValueId": 77 } },
  "attributeId": 2, "values": [101] }
```

* `IDS`: 1–10,000 ids. `FILTER`: same semantics as `GET /api/products` filters; the
  target set is snapshotted (ids + current versions) in the database when the job is
  created.
* `values` follow the attribute value rules; for multivalued attributes the whole value
  collection is **replaced**; `[]` clears the attribute.
* Invalid values for the attribute (type, cardinality, dictionary membership) → 422 at
  creation time. Zero matching products → 422 `VALIDATION_FAILED` (`code` of field error
  `REQUIRED`, field `selection`).

`GET /api/bulk-jobs/{id}`:

```json
{ "id": 9, "status": "RUNNING", "attributeId": 2, "selectionMode": "FILTER",
  "totalCount": 12000, "processedCount": 4000, "updatedCount": 3950,
  "skippedCount": 40, "failedCount": 0, "conflictCount": 10,
  "errorMessage": null,
  "createdAt": "...", "startedAt": "...", "finishedAt": null }
```

`status`: `PENDING` → `RUNNING` → `COMPLETED` | `FAILED`.

`GET /api/bulk-jobs/{id}/items?outcome=PROBLEMS&page=0&size=50` — paginated per-product
results. `outcome` optional: `UPDATED`, `SKIPPED`, `FAILED`, `CONFLICT`, `PENDING` or
`PROBLEMS` (= SKIPPED + FAILED + CONFLICT).

```json
{ "items": [ { "productId": 1002, "productName": "...", "ean": "...",
               "status": "SKIPPED", "errorCode": "ATTRIBUTE_NOT_APPLICABLE",
               "message": "'Publisher' does not apply to the product's category" } ],
  "page": 0, "size": 50, "totalElements": 50, "totalPages": 1 }
```

Item error codes: `PRODUCT_NOT_FOUND` (FAILED), `VERSION_CONFLICT` (CONFLICT),
`ATTRIBUTE_NOT_APPLICABLE` (SKIPPED), `REQUIRED_ATTRIBUTE_MISSING` (SKIPPED),
`VALIDATION_FAILED` (SKIPPED), `UNEXPECTED_ERROR` (FAILED).

## 5. Transaction boundaries

| Operation | Boundary | Concurrency control |
|---|---|---|
| Create / update product | One `@Transactional` service call (`ProductCommandService`) | Update locks the product row first (`FOR UPDATE`, same order as bulk), explicit client-version check + JPA `@Version` guarded `UPDATE ... WHERE version = ?`; parent row always updated (`updated_at`) so attribute-only changes bump the version. |
| Create dictionary value | Single statement `INSERT ... ON CONFLICT DO NOTHING` | Unique constraint `(dictionary_id, normalized_value)`. |
| Create bulk job | One transaction: insert job + `INSERT INTO bulk_job_item SELECT ...` snapshot | — |
| Process bulk batch (≤ 250 products) | One `TransactionTemplate` transaction per batch, product rows locked `FOR UPDATE` in id order; items + job counters updated in the same transaction | Expected version from snapshot; guarded `UPDATE product ... WHERE version = expected`. If a batch fails unexpectedly it is retried product-by-product (one transaction each) to isolate the failure. |

## 6. Frontend architecture

```
frontend/src/
  app/            App shell, router, QueryClient, MUI theme
  features/
    product-list/   list page, filters bound to URL, table, selection, pagination
    product-editor/ create/edit page, DynamicAttributeForm and attribute fields
    bulk-update/    BulkUpdateDialog, BulkJobProgress, bulk results page
  entities/
    product/ category/ attribute/ dictionary/   API functions, types, query hooks
  shared/
    api/ (http client, ProblemDetail parsing)  components/  hooks/  utils/
```

State: URL search params (filters/sort/pagination) · TanStack Query (server state,
polling) · React Hook Form (editor) · local state (selection, dialogs).

## 7. Deployment

`docker compose up --build` starts `postgres` (healthcheck `pg_isready`), `backend`
(depends on healthy postgres; healthcheck on `/actuator/health/readiness`, which turns UP only
after the startup seeding finished; on first start seeds the *small* dataset if the catalog is empty) and `frontend` (nginx, depends on healthy
backend). URLs: frontend <http://localhost:3080>, backend <http://localhost:8080/api>.
