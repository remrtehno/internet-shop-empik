# Implementation Plan

Living checklist. Updated after every phase so work can resume without losing decisions.

## Environment (checked 2026-12-08)

| Tool | Status | Consequence |
|---|---|---|
| Java | Temurin **25** works; a `temurin-21.jdk` folder exists but is empty | Backend compiles with `maven.compiler.release=21` on JDK 25; Docker images use JDK/JRE 21. |
| Maven | via Maven Wrapper (`backend/mvnw`, Maven 3.10.2) | — |
| Node / npm | Node 22.23, npm 10.9 | User-level `.npmrc` points to an authenticated corporate registry (401) → project `frontend/.npmrc` uses the public registry. |
| Docker | Docker 29 (colima). Colima VM had to be force-restarted. | Testcontainers + Compose available. |
| Spring Initializr | Only offers Spring Boot ≥ 4.0 | Using **Spring Boot 4.2.0** (current stable) instead of the EOL 3.5 line. |
| Ports | Host port 3000 already in use | Frontend container published on **3080**. |

## Key decisions (details in `docs/decisions/`)

1. Modular monolith, package-by-feature (`ADR-001`).
2. Typed EAV in PostgreSQL (`ADR-002`).
3. Adjacency list + recursive CTE (`ADR-003`).
4. Optimistic locking with an explicit, uniform version protocol (`ADR-004`).
5. Database-backed bulk jobs with a single bounded worker and DB snapshot of targets (`ADR-005`).
6. Completeness computed per page, not stored (`ADR-006`).
7. Offset pagination (`ADR-007`).
8. Server-side autocomplete + generated normalized column (`ADR-008`).
9. Frontend state: URL + TanStack Query + RHF, no Redux (`ADR-009`).

## Phases

- [x] 0. Inspect environment, read spec, init git, architecture + plan docs
- [x] 1. Backend + frontend skeletons, Docker Compose, Postgres
- [x] 2. Flyway schema (all tables, constraints, indexes)
- [x] 3. Category hierarchy + inherited attributes
- [x] 4. Product domain + `ProductValidator` (unit tests)
- [x] 5. Product CRUD + optimistic locking (integration tests)
- [x] 6. Product list queries, filters, completeness, pagination
- [x] 7. Dictionary search + creation
- [x] 8. Frontend product list + URL state
- [x] 9. Frontend dynamic product editor
- [x] 10. Bulk job processing (backend)
- [x] 11. Frontend bulk update workflow
- [x] 12. Data generator (small/full profiles)
- [x] 13. Integration + frontend + Playwright tests
- [x] 14. Full dataset performance verification (`docs/PERFORMANCE.md`)
- [ ] 15. Documentation (README, GUIDE, AI_USAGE), final review

## Assumptions

* Repository root is this workspace directory (the spec's `product-catalog/` folder name
  is illustrative).
* EAN: 8, 12, 13 or 14 digits (EAN-8, UPC-A, EAN-13, GTIN-14) with a valid GS1 check digit.
* Blank text values in requests are ignored (treated as "not populated"); `null` list
  elements are rejected.
* PUT is full replacement of the attribute state.
* A no-op PUT still counts as a mutation (version and `updated_at` change).
* Products and bulk job items are never deleted through the API (no delete endpoint was
  requested); `bulk_job_item.product_id` has no FK so job history survives future deletes.
