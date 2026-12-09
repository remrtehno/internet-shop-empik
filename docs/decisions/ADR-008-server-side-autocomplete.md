# ADR-008: Server-side dictionary autocomplete with a generated normalized column

Status: accepted

## Context

Dictionaries can be large (50,000 publishers in the generated data). Users pick values by typing, and can create
new values from the editor. Values must be unique ignoring case and surrounding whitespace, also under concurrent
creation.

## Decision

* `dictionary_value.value` is stored trimmed (CHECK constraint, service trims input). `normalized_value` is a
  generated column `lower(value)` with `UNIQUE (dictionary_id, normalized_value)` (`V1__catalog_metadata.sql`).
* Search (`DictionaryValueRepository.search`): `normalized_value LIKE '%term%'` (LIKE-escaped user input), ordered by
  "starts with term" first, then alphabetically, then id; pages of 20 with `hasNext` computed by fetching one extra
  row (no count). A trigram GIN index serves the substring predicate; the unique index serves browsing.
* Creation: `INSERT ... ON CONFLICT ON CONSTRAINT uq_dictionary_value_normalized DO NOTHING RETURNING id`; if nothing
  was inserted, the existing row is returned in a 409 `DICTIONARY_VALUE_ALREADY_EXISTS` with `existingValue`.
* Frontend (`DictionaryValueAutocomplete`): 300 ms debounce, results keyed by the query string (stale responses
  cannot overwrite newer ones), more pages on scroll. Selected values are displayed from `dictionaryValues` in the
  product payload or resolved with `?ids=`.

## Reasoning

* Sending 50,000 values to the browser is wasteful; the server returns 20 at a time in 4–10 ms end to end.
* The database constraint is the final arbiter of uniqueness, so concurrent creation produces exactly one row
  without exceptions (`DictionaryIntegrationTest.concurrentCreationOfTheSameValueYieldsExactlyOneRow`).

## Trade-offs

* Terms shorter than three characters cannot use the trigram index; PostgreSQL scans the dictionary (6.8 ms for
  50,000 values).
* `lower()` is not full Unicode case folding or accent-insensitive matching.

## When something else becomes preferable

Millions of values, fuzzy/typo-tolerant matching or relevance ranking: a search engine, or `pg_trgm` similarity
ordering. Small static dictionaries (under a few hundred values) could simply be loaded once on the client.
