-- Add only the reviewed SKT category labels absent from the shared reference catalog.
-- Existing aliases are authoritative by normalized identity and are never rewritten.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

INSERT INTO partner_category_alias (carrier_code, source_label, category_code)
SELECT 'SKT', aliases.source_label, aliases.category_code
FROM (VALUES
    ('카페/아이스크림', '푸드'),
    ('피자/치킨', '푸드'),
    ('여행', '여행/교통'),
    ('영화/공연/전시', '문화/여가'),
    ('콘텐츠', '문화/여가'),
    ('금융/통신', '생활/편의'),
    ('반려동물', '생활/편의')
) AS aliases(source_label, category_code)
JOIN partner_category category
  ON category.code = aliases.category_code
 AND category.active IS TRUE
WHERE NOT EXISTS (
    SELECT 1
    FROM partner_category_alias existing
    WHERE existing.carrier_code = 'SKT'
      AND upper(btrim(existing.source_label)) = upper(btrim(aliases.source_label))
)
ON CONFLICT DO NOTHING;

-- Derive only from active benefit/policy rows. Every nonblank active source label
-- must resolve, and all resolved evidence for the partner must agree on one active category.
WITH source_labels AS (
    SELECT DISTINCT b.partnerId AS partner_id,
           policy.carrier AS carrier_code,
           btrim(policy.sourceCategory) AS source_label
    FROM benefit b
    JOIN benefitCarrierPolicy policy ON policy.benefitId = b.benefitId
    JOIN partner partner ON partner.partnerId = b.partnerId
    WHERE b.active IS TRUE
      AND policy.active IS TRUE
      AND partner.category IS NULL
      AND policy.sourceCategory IS NOT NULL
      AND btrim(policy.sourceCategory) <> ''
), resolved_labels AS (
    SELECT labels.partner_id,
           CASE
               WHEN canonical.code IS NOT NULL THEN
                   CASE WHEN canonical.active IS TRUE THEN canonical.code END
               WHEN alias_category.active IS TRUE THEN alias_category.code
           END AS category_code
    FROM source_labels labels
    LEFT JOIN partner_category canonical
      ON upper(btrim(canonical.code)) = upper(labels.source_label)
    LEFT JOIN partner_category_alias alias
      ON canonical.code IS NULL
     AND alias.carrier_code = labels.carrier_code
     AND upper(btrim(alias.source_label)) = upper(labels.source_label)
    LEFT JOIN partner_category alias_category
      ON alias_category.code = alias.category_code
), unambiguous_categories AS (
    SELECT partner_id, min(category_code) AS category_code
    FROM resolved_labels
    GROUP BY partner_id
    HAVING count(*) = count(category_code)
       AND count(DISTINCT category_code) = 1
)
UPDATE partner target
SET category = resolved.category_code
FROM unambiguous_categories resolved
WHERE target.partnerId = resolved.partner_id
  AND target.category IS NULL;
