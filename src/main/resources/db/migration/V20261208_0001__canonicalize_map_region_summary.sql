-- 지역 키 표기 차이를 전국 집계에서 한 번만 정규화한다.
-- 부모가 단 하나로 특정되는 동일 시/동 조합만 접고, 복수 부모는 원본 키를 유지한다.
CREATE MATERIALIZED VIEW map_region_store_summary_canonical AS
WITH source_rows AS MATERIALIZED (
    SELECT summary.aggregation_unit, summary.region_type, summary.region_key,
           summary.region_name, summary.category, summary.store_count,
           anchor.latitude, anchor.longitude
    FROM map_region_store_summary summary
    JOIN map_region_anchor anchor
      ON anchor.region_type = summary.region_type AND anchor.region_key = summary.region_key
), parsed AS (
    SELECT source_rows.*,
           string_to_array(region_key, '|') AS key_parts,
           (string_to_array(region_key, '|'))[1] AS city_part,
           (string_to_array(region_key, '|'))[2] AS town_part,
           (string_to_array(region_key, '|'))[3] AS dong_part
    FROM source_rows
), parent_candidates AS MATERIALIZED (
    SELECT DISTINCT
           parts[1] AS city_part,
           regexp_replace(parts[2], ' [^ ]+구$', '') AS base_town,
           parts[2] AS parent_town,
           parts[3] AS dong_part
    FROM map_store_cluster_region mapped
    CROSS JOIN LATERAL (VALUES (string_to_array(mapped.legal_dong_region_key, '|'))) keys(parts)
    WHERE mapped.legal_dong_region_type = 'LEGAL_DONG'
      AND cardinality(parts) = 3
      AND parts[2] ~ '시 [^ ]+구$'
      AND parts[3] ~ '(동|가)$'
), unique_parents AS MATERIALIZED (
    SELECT city_part, base_town, dong_part,
           MIN(parent_town) AS parent_town,
           COUNT(DISTINCT parent_town) AS parent_count
    FROM parent_candidates
    GROUP BY city_part, base_town, dong_part
), mapped_rows AS (
    SELECT parsed.aggregation_unit, parsed.region_type, parsed.region_key,
           parsed.region_name, parsed.category, parsed.store_count, parsed.latitude, parsed.longitude,
           CASE
               WHEN parsed.region_type = 'LEGAL_DONG'
                AND cardinality(parsed.key_parts) = 3
                AND parsed.town_part ~ '시$'
                AND candidate.parent_count = 1
               THEN CONCAT_WS('|', parsed.city_part, candidate.parent_town, parsed.dong_part)
               WHEN parsed.region_type = 'LEGAL_DONG'
                AND cardinality(parsed.key_parts) = 3
                AND parsed.town_part = parsed.dong_part
                AND parsed.city_part = '세종'
               THEN CONCAT_WS('|', parsed.city_part, '세종특별자치시', parsed.dong_part)
               ELSE parsed.region_key
           END AS canonical_key
    FROM parsed
    LEFT JOIN unique_parents candidate
      ON candidate.city_part = parsed.city_part
     AND candidate.dong_part = parsed.dong_part
     AND candidate.base_town = parsed.town_part
), category_counts AS (
    SELECT aggregation_unit, region_type, canonical_key, MIN(region_name) AS region_name, category,
           SUM(store_count)::bigint AS store_count
    FROM mapped_rows
    GROUP BY aggregation_unit, region_type, canonical_key, category
), weights AS (
    SELECT aggregation_unit, region_type, canonical_key,
           SUM(store_count)::numeric AS weight,
           SUM(latitude * store_count)::numeric AS weighted_latitude,
           SUM(longitude * store_count)::numeric AS weighted_longitude,
           AVG(latitude)::numeric AS fallback_latitude,
           AVG(longitude)::numeric AS fallback_longitude
    FROM mapped_rows
    GROUP BY aggregation_unit, region_type, canonical_key
)
SELECT counts.aggregation_unit, counts.region_type, md5(counts.canonical_key) AS region_hash,
       counts.canonical_key AS region_key, counts.region_name, counts.category, counts.store_count,
       COALESCE(weights.weighted_latitude / NULLIF(weights.weight, 0), weights.fallback_latitude)::double precision AS latitude,
       COALESCE(weights.weighted_longitude / NULLIF(weights.weight, 0), weights.fallback_longitude)::double precision AS longitude
FROM category_counts counts
JOIN weights USING (aggregation_unit, region_type, canonical_key)
WITH DATA;

CREATE UNIQUE INDEX uq_map_region_store_summary_canonical_lookup
    ON map_region_store_summary_canonical (aggregation_unit, region_type, region_key, category);
CREATE INDEX idx_map_region_store_summary_canonical_viewport
    ON map_region_store_summary_canonical (aggregation_unit, category, region_type, latitude, longitude)
    INCLUDE (region_hash, region_key, region_name, store_count);
ANALYZE map_region_store_summary_canonical;
