# ADR-007: Offset pagination with a deterministic tiebreaker

Status: accepted

## Context

The product list needs page numbers, total counts, sort by name or modification date, and shareable URLs
(`?page=3&size=25`).

## Decision

`LIMIT :size OFFSET :page*size` with an allowlisted `ORDER BY` (`ProductSort`: `name` or `updatedAt`, `asc|desc`)
and `id` as tiebreaker in the same direction, so pages never overlap or skip rows with equal sort keys. `size` 1–100
(default 25), `page` ≤ 10,000. The count query is skipped when the first page is not full.

## Reasoning

* Directly supports "page N of M" and URLs the UI can restore.
* Indexes `(updated_at, id)` and `(name, id)` serve both directions; the first page costs 0.12 ms.
* At 200,000 products even the last page is 90 ms end to end (`docs/PERFORMANCE.md`).

## Trade-offs

* Cost grows with the offset (Q3: the last page scans 200k index entries).
* Rows inserted or updated between page requests can shift pages (acceptable for a back-office list).
* The exact count is a second query on every request (17–56 ms on the full dataset for broad filters).

## When keyset pagination becomes preferable

Millions of rows, infinite scrolling, or API consumers iterating through the whole catalog. Keyset
(`WHERE (updated_at, id) < (:lastUpdatedAt, :lastId)`) makes every page O(page size) but gives up arbitrary page
jumps and needs an encoded cursor in the URL.
