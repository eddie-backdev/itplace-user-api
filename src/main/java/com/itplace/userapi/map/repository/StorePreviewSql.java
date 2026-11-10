package com.itplace.userapi.map.repository;

/** Shared viewport selection contract for the JPA and single-statement JDBC paths. */
public final class StorePreviewSql {
    private StorePreviewSql() {}

    public static final String VISIBLE_STORE = """
            -- 숫자 좌표와 geometry bbox의 중복 selectivity가 제휴사 조인을 왜곡하지 않게 분리한다.
            WITH visible_store AS MATERIALIZED (
                SELECT
                    s.storeId AS "storeId",
                    p.partnerId AS "partnerId",
                    s.storeName AS "storeName",
                    s.business AS "business",
                    p.partnerName AS "partnerName",
                    p.category AS "category",
                    p.image AS "image",
                    ST_Y(s.location::geometry) AS "latitude",
                    ST_X(s.location::geometry) AS "longitude",
                    s.address AS "address",
                    s.roadName AS "roadName",
                    s.roadAddress AS "roadAddress",
                    s.postCode AS "postCode",
                    s.hasCoupon AS "hasCoupon",
                    s.latitude::double precision AS numeric_latitude,
                    s.longitude::double precision AS numeric_longitude
                FROM store s
                JOIN partner p ON s.partnerId = p.partnerId
                WHERE s.location IS NOT NULL
                  AND s.active = true
                  -- 혜택 제휴사를 한 번만 계산해 매장마다 정책을 다시 조인하지 않는다.
                  AND s.partnerId = ANY (ARRAY(
                      SELECT DISTINCT b.partnerId
                      FROM benefit b
                      JOIN benefitCarrierPolicy bcp ON bcp.benefitId = b.benefitId
                      WHERE b.active = true
                        AND bcp.active = true
                        ))
                  AND (:category IS NULL OR p.category = :category)
                  AND map_store_partner_matches(s.mapNormalizedName, s.mapNormalizedBusiness, p.mapNormalizedName)
                  AND s.location && ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)
            )
            """;
    public static final String COLUMNS = """
            "storeId", "partnerId", "storeName", "business", "partnerName", "category",
                   "image", "latitude", "longitude", "address", "roadName", "roadAddress",
                   "postCode", "hasCoupon"
            """;
    public static final String FILTER = """
            FROM visible_store
            WHERE numeric_longitude BETWEEN :minLng AND :maxLng
              AND numeric_latitude BETWEEN :minLat AND :maxLat
            """;
    public static final String ORDER = "ABS(numeric_latitude - :centerLat) + ABS(numeric_longitude - :centerLng), \"storeId\"";
    public static final String IN_VIEW = VISIBLE_STORE + " SELECT " + COLUMNS + FILTER
            + " ORDER BY " + ORDER + " LIMIT :limit";
}
