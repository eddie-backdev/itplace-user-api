SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '120s';

ALTER TABLE store
    ADD COLUMN IF NOT EXISTS mapNormalizedAddress text
    GENERATED ALWAYS AS (map_normalize_name(COALESCE(NULLIF(roadAddress, ''), address))) STORED;

CREATE OR REPLACE FUNCTION map_store_partner_matches(
    store_name text, business_name text, partner_name text, address_name text
) RETURNS boolean
LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
    SELECT CASE
        WHEN partner_name = '다락' THEN
            store_name = '다락'
            AND address_name IN ('인천중구신포로23번길104', '인천광역시중구신포로23번길104')
            AND (strpos(business_name, '카페') > 0 OR strpos(business_name, '커피숍') > 0
                 OR strpos(business_name, '커피전문점') > 0)
        WHEN partner_name = '미니창고다락' THEN
            (store_name LIKE '다락%' OR store_name LIKE '미니창고다락%')
            AND (strpos(business_name, '보관') > 0 OR strpos(business_name, '저장') > 0)
            AND (store_name LIKE '%점' OR store_name LIKE '%역' OR business_name LIKE '%다락')
        ELSE public.map_store_partner_matches(store_name, business_name, partner_name)
    END
$$;

DO $$
BEGIN
    IF to_regclass('map_region_store_summary') IS NOT NULL THEN
        DROP MATERIALIZED VIEW map_region_store_summary;
        CREATE MATERIALIZED VIEW map_region_store_summary AS
        WITH eligible_partner AS MATERIALIZED (
            SELECT DISTINCT b.partnerId
            FROM benefit b
            JOIN benefitCarrierPolicy bcp ON bcp.benefitId = b.benefitId
            WHERE COALESCE(b.active, true) = true AND COALESCE(bcp.active, true) = true
        ), eligible_store AS MATERIALIZED (
            SELECT s.storeId, COALESCE(p.category, '') AS category
            FROM store s
            JOIN partner p ON p.partnerId = s.partnerId
            JOIN eligible_partner eligible ON eligible.partnerId = s.partnerId
            WHERE s.location IS NOT NULL AND s.active = true
              AND (p.mapNormalizedName NOT IN ('다락', '미니창고다락')
                   OR map_store_partner_matches(
                       s.mapNormalizedName, s.mapNormalizedBusiness,
                       p.mapNormalizedName, s.mapNormalizedAddress))
        ), region_member AS (
            SELECT 'CITY'::VARCHAR(20) AS aggregation_unit, 'CITY'::VARCHAR(20) AS region_type,
                   mapped.city_region_key AS region_key, mapped.city_region_name AS region_name,
                   mapped.city_region_hash AS region_hash, eligible_store.category
            FROM eligible_store JOIN map_store_cluster_region mapped ON mapped.store_id = eligible_store.storeId
            UNION ALL
            SELECT 'TOWN'::VARCHAR(20), mapped.town_region_type, mapped.town_region_key,
                   mapped.town_region_name, mapped.town_region_hash, eligible_store.category
            FROM eligible_store JOIN map_store_cluster_region mapped ON mapped.store_id = eligible_store.storeId
            UNION ALL
            SELECT 'LEGAL_DONG'::VARCHAR(20), mapped.legal_dong_region_type, mapped.legal_dong_region_key,
                   mapped.legal_dong_region_name, mapped.legal_dong_region_hash, eligible_store.category
            FROM eligible_store JOIN map_store_cluster_region mapped ON mapped.store_id = eligible_store.storeId
        )
        SELECT aggregation_unit, region_type, region_hash, region_key,
               MIN(region_name) AS region_name, category, COUNT(*)::BIGINT AS store_count
        FROM region_member
        WHERE region_key IS NOT NULL AND region_hash IS NOT NULL
        GROUP BY aggregation_unit, region_type, region_hash, region_key, category
        WITH DATA;
        CREATE UNIQUE INDEX uq_map_region_store_summary_lookup
            ON map_region_store_summary (aggregation_unit, region_type, region_hash, category);
        CREATE INDEX idx_map_region_store_summary_cluster_lookup
            ON map_region_store_summary (aggregation_unit, category, region_type, region_key)
            INCLUDE (region_hash, region_name, store_count);
        COMMENT ON MATERIALIZED VIEW map_region_store_summary IS
            '지도 클러스터 조회용 행정구역·카테고리별 활성 혜택 파트너의 매장 수';
        IF to_regclass('map_region_store_summary_state') IS NOT NULL THEN
            UPDATE map_region_store_summary_state SET last_refreshed_at = CURRENT_TIMESTAMP WHERE singleton = true;
        END IF;
        ANALYZE map_region_store_summary;
    END IF;
END $$;
