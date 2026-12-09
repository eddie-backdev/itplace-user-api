-- Retain KT's official group label and restore only source-identity mappings reviewed against official carrier details.
-- C23 (플레이) is too broad for the app catalog; its mappings are explicit partner-source overrides.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

UPDATE benefitCarrierPolicy
SET sourceCategory = CASE
    WHEN sourceKey ~ '^KT:c21[0-9]+$' THEN '푸드'
    WHEN sourceKey ~ '^KT:c22[0-9]+$' THEN '쇼핑'
    WHEN sourceKey ~ '^KT:c23[0-9]+$' THEN '플레이'
END
WHERE carrier = 'KT'
  AND sourceCategory IS NULL
  AND (sourceKey ~ '^KT:c21[0-9]+$' OR sourceKey ~ '^KT:c22[0-9]+$' OR sourceKey ~ '^KT:c23[0-9]+$');

WITH reviewed_category_sources(carrier_code, source_key, category_code) AS (
    VALUES
        ('KT', 'KT:c2288', '쇼핑'),
        ('KT', 'KT:c2198', '푸드'),
        ('KT', 'KT:c23186', '엑티비티'),
        ('KT', 'KT:c21143', '푸드'),
        ('KT', 'KT:c22151', '쇼핑'),
        ('KT', 'KT:c2392', '문화/여가'),
        ('KT', 'KT:c23105', '여행/교통'),
        ('KT', 'KT:c23144', '교육'),
        ('KT', 'KT:c23167', '문화/여가'),
        ('KT', 'KT:c23195', '여행/교통'),
        ('KT', 'KT:c23187', '생활/편의'),
        ('KT', 'KT:c2294', '쇼핑'),
        ('KT', 'KT:c23191', '생활/편의'),
        ('KT', 'KT:c21122', '푸드'),
        ('KT', 'KT:c23125', '여행/교통'),
        ('KT', 'KT:c22193', '생활/편의'),
        ('KT', 'KT:c21102', '푸드'),
        ('KT', 'KT:c2184', '푸드'),
        ('KT', 'KT:c23225', '여행/교통'),
        ('KT', 'KT:c22150', '쇼핑'),
        ('KT', 'KT:c2377', '여행/교통'),
        ('KT', 'KT:c22194', '쇼핑'),
        ('KT', 'KT:c23226', '문화/여가'),
        ('KT', 'KT:c23138', '교육'),
        ('KT', 'KT:c21209', '푸드'),
        ('KT', 'KT:c23178', '여행/교통'),
        ('KT', 'KT:c23217', '문화/여가'),
        ('KT', 'KT:c23224', '교육'),
        ('KT', 'KT:c22196', '쇼핑'),
        ('KT', 'KT:c23228', '쇼핑'),
        ('KT', 'KT:c23162', '엑티비티'),
        ('KT', 'KT:c22186', '쇼핑'),
        ('KT', 'KT:c22192', '쇼핑'),
        ('KT', 'KT:c23115', '엑티비티'),
        ('KT', 'KT:c2380', '문화/여가'),
        ('KT', 'KT:c23159', '엑티비티'),
        ('KT', 'KT:c23173', '여행/교통'),
        ('KT', 'KT:c21189', '푸드'),
        ('KT', 'KT:c23179', '여행/교통'),
        ('KT', 'KT:c23206', '생활/편의'),
        ('KT', 'KT:c23235', '교육'),
        ('KT', 'KT:c22113', '생활/편의'),
        ('KT', 'KT:c2193', '푸드'),
        ('KT', 'KT:c21195', '푸드'),
        ('KT', 'KT:c2397', '문화/여가'),
        ('KT', 'KT:c22114', '생활/편의'),
        ('KT', 'KT:c22174', '쇼핑'),
        ('KT', 'KT:c23202', '여행/교통'),
        ('KT', 'KT:c23234', '문화/여가'),
        ('KT', 'KT:c22110', '쇼핑'),
        ('KT', 'KT:c2287', '쇼핑'),
        ('KT', 'KT:c23177', '문화/여가'),
        ('KT', 'KT:c23208', '생활/편의'),
        ('KT', 'KT:c23207', '생활/편의'),
        ('KT', 'KT:c23140', '여행/교통'),
        ('KT', 'KT:c2358', '문화/여가'),
        ('LGU', 'LGU:local711104', '푸드'),
        ('LGU', 'LGU:local605', '푸드'),
        ('LGU', 'LGU:local700', '쇼핑'),
        ('LGU', 'LGU:local638', '푸드'),
        ('LGU', 'LGU:vipcock711211', '여행/교통'),
        ('LGU', 'LGU:local655', '푸드'),
        ('LGU', 'LGU:local662', '푸드'),
        ('LGU', 'LGU:local630', '푸드'),
        ('LGU', 'LGU:local677', '푸드'),
        ('LGU', 'LGU:local688', '푸드'),
        ('LGU', 'LGU:local578', '푸드'),
        ('LGU', 'LGU:local711059', '푸드'),
        ('LGU', 'LGU:local606', '푸드'),
        ('LGU', 'LGU:local701', '쇼핑'),
        ('LGU', 'LGU:local711103', '뷰티/건강'),
        ('LGU', 'LGU:local563', '푸드'),
        ('LGU', 'LGU:local666', '푸드'),
        ('LGU', 'LGU:local580', '푸드'),
        ('LGU', 'LGU:local670', '푸드'),
        ('LGU', 'LGU:local651', '푸드'),
        ('LGU', 'LGU:local683', '푸드'),
        ('LGU', 'LGU:local560', '푸드'),
        ('LGU', 'LGU:local622', '푸드'),
        ('LGU', 'LGU:local702', '푸드'),
        ('LGU', 'LGU:local453', '푸드'),
        ('LGU', 'LGU:local609', '푸드'),
        ('LGU', 'LGU:local636', '푸드'),
        ('LGU', 'LGU:local647', '푸드'),
        ('LGU', 'LGU:vipcock391', '쇼핑'),
        ('LGU', 'LGU:local667', '푸드'),
        ('LGU', 'LGU:local658', '푸드'),
        ('LGU', 'LGU:local664', '푸드'),
        ('LGU', 'LGU:vipcock711008', '푸드'),
        ('LGU', 'LGU:local449', '푸드'),
        ('LGU', 'LGU:local685', '푸드'),
        ('LGU', 'LGU:vipcock405', '생활/편의'),
        ('LGU', 'LGU:local711105', '푸드'),
        ('LGU', 'LGU:local535', '푸드'),
        ('LGU', 'LGU:local624', '쇼핑'),
        ('SKT', 'SKT:6002적립형', '쇼핑'),
        ('SKT', 'SKT:6002할인형', '쇼핑')
), active_policies AS (
    SELECT b.partnerId AS partner_id, policy.benefitCarrierPolicyId AS policy_id,
           category.code AS category_code
    FROM benefit b
    JOIN benefitCarrierPolicy policy ON policy.benefitId = b.benefitId
    LEFT JOIN reviewed_category_sources reviewed
      ON reviewed.carrier_code = policy.carrier AND reviewed.source_key = policy.sourceKey
    LEFT JOIN partner_category category
      ON category.code = reviewed.category_code AND category.active IS TRUE
    WHERE b.active IS TRUE AND policy.active IS TRUE
), unambiguous_categories AS (
    SELECT partner_id, min(category_code) AS category_code
    FROM active_policies
    GROUP BY partner_id
    HAVING count(*) = count(category_code)
       AND count(DISTINCT category_code) = 1
)
UPDATE partner target
SET category = resolved.category_code
FROM unambiguous_categories resolved
WHERE target.partnerId = resolved.partner_id
  AND target.category IS NULL;
