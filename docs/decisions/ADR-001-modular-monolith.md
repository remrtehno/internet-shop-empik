# ADR-001: Single Spring Boot application with package-by-feature organization

Status: accepted

## Context

An internal catalog tool used by catalog employees, built and maintained by a small team. One relational data model
(categories, attributes, dictionaries, products, values) with cross-cutting invariants: a product write must see its
category's inherited attributes and the dictionaries in the same transaction.

## Decision

One Spring Boot application in a single Maven module with logical feature packages under `com.catalog`: `category`,
`attribute`, `dictionary`, `product` (`domain`, `persistence`, `service`, `query`, `web`), `bulk`, `common`,
`infrastructure`. One PostgreSQL database. The React SPA is a separate build served by nginx. Dependencies point one
way: `bulk` → `product` → `category` / `attribute` / `dictionary`; `common` depends on nothing.

This is intentionally a straightforward package-by-feature layout rather than a multi-module Maven build, Spring
Modulith setup, or microservices architecture: there are no cross-module adapters, event buses, or
single-implementation service interfaces.

## Reasoning

* The ACTIVE invariant spans categories, attributes, dictionaries and products. In one process it is enforced in one
  database transaction (`ProductCommandService.update`, `BulkBatchProcessor.processInTransaction`); across services
  it would need sagas or duplicated read models.
* One deployable and one Maven module keep build times fast, navigation simple, and local setup to
  `docker compose up --build`.
* Package-by-feature keeps each feature's controller, service, DTOs and SQL together (and isolates `product.domain`
  from persistence/web dependencies so validation rules are fast to unit-test).

## Trade-offs

* Feature packages share one database schema and JVM; boundaries are kept clean by convention and package visibility
  (e.g., package-private `BulkBatchProcessor` and `BulkItemOutcome`), not by separate artifacts or module tooling.
* The bulk worker runs inside the web process; a long job competes with requests for the same JVM and connection
  pool (bounded: one worker thread, one connection at a time).

## When another approach becomes preferable

Multi-module builds / enforced modular boundaries (e.g., Spring Modulith) or microservices become preferable when
multiple teams own separate bounded contexts, need independent release cadences, or require independent scaling for
search or bulk processing.
