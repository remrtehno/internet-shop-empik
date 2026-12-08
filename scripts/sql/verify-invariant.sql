-- ACTIVE products that miss an effective (inherited or direct) required attribute. Must always return 0.
-- Same query as CatalogDataGenerator.INVARIANT_VIOLATIONS_SQL and the test helper InvariantSql.
WITH RECURSIVE ancestry AS (
    SELECT c.id AS category_id, c.id AS ancestor_id, c.parent_id, 0 AS depth FROM category c
    UNION ALL
    SELECT a.category_id, p.id, p.parent_id, a.depth + 1
    FROM ancestry a JOIN category p ON p.id = a.parent_id
    WHERE a.depth < 64
), required_attribute AS (
    SELECT DISTINCT a.category_id, ca.attribute_id
    FROM ancestry a JOIN category_attribute ca ON ca.category_id = a.ancestor_id
    WHERE ca.required
)
SELECT count(DISTINCT p.id) AS active_invariant_violations
FROM product p
JOIN required_attribute ra ON ra.category_id = p.category_id
WHERE p.status = 'ACTIVE'
  AND NOT EXISTS (SELECT 1 FROM product_attribute_value v
                  WHERE v.product_id = p.id AND v.attribute_id = ra.attribute_id);
