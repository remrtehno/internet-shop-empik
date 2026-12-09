# ADR-002: PostgreSQL with a typed EAV model for attribute values

Status: accepted

## Context

Attributes are defined at runtime (about 300 in the full dataset), differ per category, can be multivalued and can
reference dictionary values. The product list must filter by dictionary values, and the ACTIVE invariant must hold
on every write. Target scale: 200,000 products and about 4 million values.

## Decision

PostgreSQL with one row per value in `product_attribute_value` and one typed column per value type: `text_value`,
`number_value NUMERIC(20,6)`, `boolean_value`, `dictionary_value_id` (foreign key to `dictionary_value`).
`CHECK (num_nonnulls(...) = 1)` guarantees exactly one typed value per row; blank text is rejected by a CHECK.
Multivalued attributes are several rows. See `V2__products.sql`.

## Reasoning

* Real foreign keys: a dictionary value that is referenced cannot disappear, and the dictionary filter is a plain
  index lookup (`idx_pav_dictionary_filter (attribute_id, dictionary_value_id, product_id)`, Index Only Scan in
  `docs/PERFORMANCE.md` Q11–Q13).
* Typed columns give correct numeric comparison and storage, and let the database reject malformed values.
* Bulk updates of one attribute are set-based `DELETE` + `INSERT` for a batch of products
  (`ProductValueJdbcRepository.replaceAttributeValues`).
* PostgreSQL also provides recursive CTEs (ADR-003), trigram indexes (ADR-008), `COPY` (ADR-010) and
  `FOR UPDATE SKIP LOCKED` (ADR-005), all used here.

## Trade-offs

* About 20 value rows per product: reading one product touches several rows, and storage is larger than a JSON
  document (`product_attribute_value` is 552 MB with indexes on the full dataset).
* Cross-table rules (attribute applies to the category, value type matches the attribute type, dictionary
  membership, ACTIVE completeness) cannot be expressed as constraints; they live in `ProductValidator` and are
  applied on every write path.

## Alternatives

* **JSONB per product** (`attributes jsonb`): simpler reads, but dictionary references lose referential integrity,
  value typing becomes convention, and filtering needs GIN expression indexes per access pattern. Preferable if
  attributes were mostly free text and never filtered or referenced.
* **Document database**: same integrity concerns plus no transactions spanning categories and products in the same
  model. Preferable for heterogeneous, read-mostly content with no cross-document invariants.
* **One column per attribute** (wide table or per-category tables): fast, but every new attribute is a schema
  migration; not workable for runtime-defined attributes.
