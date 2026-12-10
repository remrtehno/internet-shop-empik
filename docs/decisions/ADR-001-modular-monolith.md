# ADR-001: Single Spring Boot application with layered package organization

Status: accepted

## Context

An internal catalog tool used by catalog employees, built and maintained by a small team. One relational data model
(categories, attributes, dictionaries, products, values) with cross-cutting invariants: a product write must see its
category's inherited attributes and the dictionaries in the same transaction.

## Decision

One Spring Boot application in a single Maven module with traditional layered packages under `com.catalog`:
`controller`, `service`, `repository`, `model`, `dto`, `exception`, `config`, and `generator` (with
`CatalogBackendApplication` at the root `com.catalog` package). One PostgreSQL database. The React SPA is a separate
build served by nginx. Dependencies flow downward through the layers: `controller` → `service` → `repository` →
`model`, with `dto` and `exception` shared across web and service boundaries.

This is intentionally a straightforward layered Spring Boot layout rather than a multi-module Maven build, Spring
Modulith setup, or microservices architecture: there are no cross-module adapters, event buses, or
single-implementation service interfaces.

## Reasoning

* The ACTIVE invariant spans categories, attributes, dictionaries and products. In one process it is enforced in one
  database transaction (`ProductCommandService.update`, `BulkBatchProcessor.processInTransaction`); across services
  it would need sagas or duplicated read models.
* One deployable and one Maven module keep build times fast, navigation simple, and local setup to
  `docker compose up --build`.
* Idiomatic layered packages (`controller`, `service`, `repository`, `model`, `dto`, `exception`, `config`,
  `generator`) are immediately familiar to Spring Boot developers, keep the package hierarchy flat and shallow, and
  keep pure domain validation (`ProductValidator`, `EanValidator`, `AttributeValueParser`, `EffectiveAttributes`)
  decoupled from persistence and web dependencies so rules are fast to unit-test.

## Trade-offs

* Domain areas share one database schema and JVM; layering boundaries are kept clean by convention rather than
  separate artifacts or module tooling.
* The bulk worker runs inside the web process; a long job competes with requests for the same JVM and connection
  pool (bounded: one worker thread, one connection at a time).

## When another approach becomes preferable

Multi-module builds / enforced modular boundaries (e.g., Spring Modulith) or microservices become preferable when
multiple teams own separate bounded contexts, need independent release cadences, or require independent scaling for
search or bulk processing.
