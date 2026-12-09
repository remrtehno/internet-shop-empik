# ADR-001: Modular monolith, package-by-feature

Status: accepted

## Context

An internal catalog tool used by catalog employees, built and maintained by a small team. One relational data model
(categories, attributes, dictionaries, products, values) with cross-cutting invariants: a product write must see its
category's inherited attributes and the dictionaries in the same transaction.

## Decision

One Spring Boot application with feature packages under `com.catalog`: `category`, `attribute`, `dictionary`,
`product` (`domain`, `persistence`, `service`, `query`, `web`), `bulk`, `common`, `infrastructure`. One PostgreSQL
database. The React SPA is a separate build served by nginx. Dependencies point one way: `bulk` → `product` →
`category` / `attribute` / `dictionary`; `common` depends on nothing.

## Reasoning

* The ACTIVE invariant spans categories, attributes, dictionaries and products. In one process it is enforced in one
  database transaction (`ProductCommandService.update`, `BulkBatchProcessor.processInTransaction`); across services
  it would need sagas or duplicated read models.
* One deployable keeps local setup to `docker compose up --build`.
* Package-by-feature keeps each module's controller, service and SQL together, so module boundaries are visible and
  can be extracted later.

## Trade-offs

* Modules share one database schema; boundaries are enforced by convention (package visibility, e.g. the
  package-private `BulkBatchProcessor` and `BulkItemOutcome`), not by separate deployments.
* The bulk worker runs inside the web process; a long job competes with requests for the same JVM and connection
  pool (bounded: one worker thread, one connection at a time).

## When another approach becomes preferable

Microservices if independent teams need to release separately, if a part (for example search or bulk processing)
needs different scaling or availability, or if the catalog becomes a shared platform for several products.
