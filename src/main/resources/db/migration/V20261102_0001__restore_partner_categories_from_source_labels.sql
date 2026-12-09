-- Restore only null categories with one unambiguous active mapping from retained source metadata.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '180s';

-- Exact labels from SKT's official category tabs, inserted before repairing
-- retained sourceCategory values. Unsupported official categories remain unmapped.
-- Source: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/list-tab1.do?pageNum=0
INSERT INTO partner_category_alias (carrier_code, source_label, category_code)
VALUES ('SKT', '카페/아이스크림', '푸드'),
       ('SKT', '피자/치킨', '푸드'),
       ('SKT', '여행', '여행/교통'),
       ('SKT', '영화/공연/전시', '문화/여가'),
       ('SKT', '콘텐츠', '문화/여가'),
       ('SKT', '금융/통신', '생활/편의'),
       ('SKT', '반려동물', '생활/편의')
ON CONFLICT (carrier_code, source_label) DO NOTHING;

WITH mapped_categories AS (
    SELECT b.partnerId AS partner_id, c.code AS category_code
    FROM benefit b
    JOIN benefitCarrierPolicy p ON p.benefitId = b.benefitId
    JOIN partner_category c ON c.code = btrim(p.sourceCategory) AND c.active
    WHERE p.sourceCategory IS NOT NULL
      AND btrim(p.sourceCategory) <> ''
    UNION
    SELECT b.partnerId AS partner_id, a.category_code
    FROM benefit b
    JOIN benefitCarrierPolicy p ON p.benefitId = b.benefitId
    JOIN partner_category_alias a
      ON a.carrier_code = p.carrier
     AND upper(btrim(a.source_label)) = upper(btrim(p.sourceCategory))
    JOIN partner_category c ON c.code = a.category_code AND c.active
    WHERE p.sourceCategory IS NOT NULL
      AND btrim(p.sourceCategory) <> ''
), unambiguous_categories AS (
    SELECT partner_id, min(category_code) AS category_code
    FROM mapped_categories
    GROUP BY partner_id
    HAVING count(*) = 1
)
UPDATE partner p
SET category = u.category_code
FROM unambiguous_categories u
WHERE p.partnerId = u.partner_id
  AND p.category IS NULL;
