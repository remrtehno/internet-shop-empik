-- EXPLAIN ANALYZE for the SQL issued by ProductListRepository / ProductFilterSql / DictionaryValueRepository,
-- with literal parameters for the full dataset (default seed). Run:
--   docker compose exec -T postgres psql -U catalog -d catalog < scripts/perf/explain.sql
\pset pager off
\timing off

\echo '=== Q1 list: first page, default sort (updated_at desc, id desc)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q2 list: total count without filters'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT count(*) FROM product p;

\echo '=== Q3 list: last page (offset 199975)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 199975;

\echo '=== Q4 list: sort by name, deep page (offset 100000)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
ORDER BY p.name ASC, p.id ASC LIMIT 25 OFFSET 100000;

\echo '=== Q5 search: common name substring, page'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE p.name ILIKE '%silent%' ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q6 search: common name substring, count'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT count(*) FROM product p WHERE p.name ILIKE '%silent%';

\echo '=== Q7 search: rare name substring, page'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE p.name ILIKE '%harbor 4%' ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q8 search: digits = name substring OR EAN prefix'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE (p.name ILIKE '%4006%' OR p.ean LIKE '4006%') ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q9 filter: category subtree (root Electronics), page'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE p.category_id IN (
    WITH RECURSIVE subtree AS (
        SELECT id, 0 AS depth FROM category WHERE id = 2
        UNION ALL
        SELECT c.id, s.depth + 1 FROM category c JOIN subtree s ON c.parent_id = s.id
        WHERE s.depth < 64
    )
    SELECT id FROM subtree)
ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q10 filter: category subtree + status, count'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT count(*) FROM product p
WHERE p.category_id IN (
    WITH RECURSIVE subtree AS (
        SELECT id, 0 AS depth FROM category WHERE id = 9
        UNION ALL
        SELECT c.id, s.depth + 1 FROM category c JOIN subtree s ON c.parent_id = s.id
        WHERE s.depth < 64
    )
    SELECT id FROM subtree)
  AND p.status = 'DRAFT';

\echo '=== Q11 filter: popular dictionary value (Brand), page'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE EXISTS (SELECT 1 FROM product_attribute_value v
              WHERE v.product_id = p.id AND v.attribute_id = 1 AND v.dictionary_value_id = 50001)
ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q12 filter: popular dictionary value (Brand), count'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT count(*) FROM product p
WHERE EXISTS (SELECT 1 FROM product_attribute_value v
              WHERE v.product_id = p.id AND v.attribute_id = 1 AND v.dictionary_value_id = 50001);

\echo '=== Q13 filter: rare publisher value, page'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE EXISTS (SELECT 1 FROM product_attribute_value v
              WHERE v.product_id = p.id AND v.attribute_id = 17 AND v.dictionary_value_id = 2001)
ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q14 combined: search + category subtree + dictionary filter'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT p.id, p.name, p.ean, p.category_id, p.status, p.updated_at FROM product p
WHERE p.name ILIKE '%the%'
  AND p.category_id IN (
    WITH RECURSIVE subtree AS (
        SELECT id, 0 AS depth FROM category WHERE id = 1
        UNION ALL
        SELECT c.id, s.depth + 1 FROM category c JOIN subtree s ON c.parent_id = s.id
        WHERE s.depth < 64
    )
    SELECT id FROM subtree)
  AND EXISTS (SELECT 1 FROM product_attribute_value v
              WHERE v.product_id = p.id AND v.attribute_id = 17 AND v.dictionary_value_id = 1)
ORDER BY p.updated_at DESC, p.id DESC LIMIT 25 OFFSET 0;

\echo '=== Q15 completeness for one page of 25 products'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
WITH RECURSIVE page_product AS (
    SELECT id, category_id FROM product WHERE id IN (SELECT id FROM product ORDER BY updated_at DESC, id DESC LIMIT 25)
), ancestry AS (
    SELECT c.id AS category_id, c.id AS ancestor_id, c.parent_id, 0 AS depth
    FROM category c
    WHERE c.id IN (SELECT DISTINCT category_id FROM page_product)
    UNION ALL
    SELECT a.category_id, p.id, p.parent_id, a.depth + 1
    FROM ancestry a
    JOIN category p ON p.id = a.parent_id
    WHERE a.depth < 64
), required_attribute AS (
    SELECT DISTINCT a.category_id, ca.attribute_id
    FROM ancestry a
    JOIN category_attribute ca ON ca.category_id = a.ancestor_id
    WHERE ca.required
)
SELECT pp.id,
       count(ra.attribute_id) AS total,
       count(ra.attribute_id) FILTER (WHERE EXISTS (
           SELECT 1 FROM product_attribute_value v
           WHERE v.product_id = pp.id AND v.attribute_id = ra.attribute_id)) AS filled
FROM page_product pp
LEFT JOIN required_attribute ra ON ra.category_id = pp.category_id
GROUP BY pp.id;

\echo '=== Q16 autocomplete: 2-character term in the 50k publisher dictionary'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT id, value FROM dictionary_value
WHERE dictionary_id = 1 AND normalized_value LIKE '%lo%'
ORDER BY (normalized_value LIKE 'lo%') DESC, normalized_value, id
LIMIT 21 OFFSET 0;

\echo '=== Q17 autocomplete: multi-word prefix'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT id, value FROM dictionary_value
WHERE dictionary_id = 1 AND normalized_value LIKE '%lotus ar%'
ORDER BY (normalized_value LIKE 'lotus ar%') DESC, normalized_value, id
LIMIT 21 OFFSET 0;

\echo '=== Q18 autocomplete: browse without a term'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT id, value FROM dictionary_value
WHERE dictionary_id = 1
ORDER BY normalized_value, id
LIMIT 21 OFFSET 0;
