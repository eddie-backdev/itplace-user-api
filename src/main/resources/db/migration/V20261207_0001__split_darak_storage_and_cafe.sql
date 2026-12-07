SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '120s';

DO $$
DECLARE
    cafe_partner_id BIGINT;
    legacy_partner_id BIGINT;
    storage_partner_id BIGINT;
    has_cafe_source BOOLEAN;
    has_cafe_store BOOLEAN;
    has_storage_source BOOLEAN;
    has_storage_store BOOLEAN;
    has_cafe_identity BOOLEAN := FALSE;
    has_storage_identity BOOLEAN := FALSE;
BEGIN
    SELECT min(partnerId) INTO legacy_partner_id
    FROM partner
    WHERE regexp_replace(lower(COALESCE(partnerName, '')), '[^가-힣a-z0-9]+', '', 'g') = '다락';

    IF (SELECT count(*) FROM partner
        WHERE regexp_replace(lower(COALESCE(partnerName, '')), '[^가-힣a-z0-9]+', '', 'g') = '다락') > 1 THEN
        RAISE EXCEPTION 'Multiple legacy partners normalize to 다락';
    END IF;

    has_cafe_source := EXISTS (SELECT 1 FROM benefitCarrierPolicy WHERE sourceKey = 'LGU:local530');
    has_storage_source := EXISTS (
        SELECT 1 FROM benefitCarrierPolicy
        WHERE sourceKey IN ('SKT:5209할인형', 'SKT:5209적립형', 'KT:c22142', 'LGU:711080')
    );
    IF to_regclass('carrierPartnerIdentity') IS NOT NULL THEN
        EXECUTE 'SELECT EXISTS (SELECT 1 FROM carrierPartnerIdentity WHERE carrier = ''LGU'' AND sourcePartnerId = ''530'')'
            INTO has_cafe_identity;
        EXECUTE 'SELECT EXISTS (SELECT 1 FROM carrierPartnerIdentity WHERE (carrier = ''SKT'' AND sourcePartnerId = ''5209'') OR (carrier = ''KT'' AND sourcePartnerId = ''C22:142'') OR (carrier = ''LGU'' AND sourcePartnerId = ''711080''))'
            INTO has_storage_identity;
    END IF;
    has_cafe_source := has_cafe_source OR has_cafe_identity;
    has_storage_source := has_storage_source OR has_storage_identity;
    has_cafe_store := EXISTS (
        SELECT 1 FROM store s
        WHERE s.active IS TRUE
          AND regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') = '다락'
          AND regexp_replace(lower(COALESCE(NULLIF(s.roadAddress, ''), s.address, '')),
                             '[^가-힣a-z0-9]+', '', 'g')
              IN ('인천중구신포로23번길104', '인천광역시중구신포로23번길104')
          AND (
              strpos(regexp_replace(lower(COALESCE(s.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '카페') > 0
              OR strpos(regexp_replace(lower(COALESCE(s.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '커피숍') > 0
              OR strpos(regexp_replace(lower(COALESCE(s.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '커피전문점') > 0
          )
    );
    CREATE TEMP TABLE darak_storage_store_evidence ON COMMIT DROP AS
    SELECT s.storeId, s.partnerId,
           regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') AS normalized_name,
           regexp_replace(lower(COALESCE(s.roadAddress, '')), '[^가-힣a-z0-9]+', '', 'g') AS normalized_road_address
    FROM store s
    WHERE s.active IS TRUE
      AND (
          regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '다락%'
          OR regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '미니창고다락%'
      )
      AND (
          regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '다락%점'
          OR regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '다락%역'
          OR regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '미니창고다락%점'
          OR regexp_replace(lower(COALESCE(s.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '미니창고다락%역'
          OR regexp_replace(lower(COALESCE(s.business, '')), '[^가-힣a-z0-9]+', '', 'g') LIKE '%다락'
      )
      AND (
          strpos(regexp_replace(lower(COALESCE(s.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '보관') > 0
          OR strpos(regexp_replace(lower(COALESCE(s.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '저장') > 0
      );
    has_storage_store := EXISTS (
        SELECT 1 FROM darak_storage_store_evidence WHERE partnerId = legacy_partner_id
    );
    IF NOT EXISTS (
        SELECT 1 FROM benefitCarrierPolicy
        WHERE sourceKey IN ('SKT:5209할인형', 'SKT:5209적립형', 'KT:c22142', 'LGU:711080', 'LGU:local530')
    ) AND NOT has_cafe_source AND NOT has_cafe_store AND NOT has_storage_source AND NOT has_storage_store THEN
        RETURN;
    END IF;

    cafe_partner_id := CASE WHEN has_cafe_source OR has_cafe_store THEN legacy_partner_id ELSE NULL END;
    IF cafe_partner_id IS NULL AND (has_cafe_source OR has_cafe_store) THEN
        -- Exact LGU:local530 evidence or the verified official venue store proves a cafe target.
        INSERT INTO partner (partnerName, image, category)
        VALUES ('다락', NULL, '푸드')
        RETURNING partnerId INTO cafe_partner_id;
    END IF;

    SELECT min(partnerId) INTO storage_partner_id
    FROM partner
    WHERE regexp_replace(lower(COALESCE(partnerName, '')), '[^가-힣a-z0-9]+', '', 'g') = '미니창고다락';
    IF (SELECT count(*) FROM partner
        WHERE regexp_replace(lower(COALESCE(partnerName, '')), '[^가-힣a-z0-9]+', '', 'g') = '미니창고다락') > 1 THEN
        RAISE EXCEPTION 'Multiple storage partners normalize to 미니창고 다락';
    END IF;

    -- Create the missing storage target only when an exact official source key proves it exists.
    IF storage_partner_id IS NULL AND has_storage_source THEN
        INSERT INTO partner (partnerName, image, category)
        VALUES ('미니창고 다락', NULL, '생활/편의')
        RETURNING partnerId INTO storage_partner_id;
    END IF;
    IF storage_partner_id = cafe_partner_id THEN
        RAISE EXCEPTION 'Storage and cafe partner identities resolve to the same row';
    END IF;

    -- Preserve the cafe row and drop only an image known to be shared with storage branding.
    UPDATE partner cafe SET partnerName = '다락',
        image = CASE
            WHEN (storage_partner_id IS NOT NULL AND
                  cafe.image = (SELECT storage.image FROM partner storage WHERE storage.partnerId = storage_partner_id))
                 OR regexp_replace(split_part(lower(COALESCE(cafe.image, '')), '?', 1), '^.*/', '') = 'dalock.png'
            THEN NULL
            ELSE cafe.image
        END,
        category = '푸드'
    WHERE cafe.partnerId = cafe_partner_id;
    IF storage_partner_id IS NOT NULL THEN
        UPDATE partner SET partnerName = '미니창고 다락', category = '생활/편의'
        WHERE partnerId = storage_partner_id;
    END IF;

    -- Rehome active storage branches already attached to the legacy combined partner.
    IF storage_partner_id IS NOT NULL THEN
        UPDATE store old_store
        SET active = FALSE, inactivatedAt = COALESCE(old_store.inactivatedAt, CURRENT_TIMESTAMP)
        WHERE old_store.partnerId = legacy_partner_id AND old_store.active IS TRUE
          AND EXISTS (SELECT 1 FROM darak_storage_store_evidence e WHERE e.storeId = old_store.storeId)
          AND EXISTS (
              SELECT 1 FROM store current_store
              WHERE current_store.partnerId = storage_partner_id
                AND current_store.active IS TRUE
                AND EXISTS (
                    SELECT 1 FROM darak_storage_store_evidence e
                    WHERE e.storeId = old_store.storeId
                      AND (
                          (NULLIF(old_store.sourcePlaceId, '') IS NOT NULL
                              AND current_store.sourcePlaceId = old_store.sourcePlaceId)
                          OR (
                              regexp_replace(lower(COALESCE(current_store.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') = e.normalized_name
                              AND regexp_replace(lower(COALESCE(current_store.roadAddress, '')), '[^가-힣a-z0-9]+', '', 'g') = e.normalized_road_address
                          )
                      )
                )
          );

        UPDATE store old_store SET partnerId = storage_partner_id
        WHERE old_store.partnerId = legacy_partner_id AND old_store.active IS TRUE
          AND EXISTS (SELECT 1 FROM darak_storage_store_evidence e WHERE e.storeId = old_store.storeId);
    ELSE
        -- Without an exact carrier source key, keep uncertain storage-looking rows out of the cafe.
        UPDATE store old_store
        SET active = FALSE, inactivatedAt = COALESCE(old_store.inactivatedAt, CURRENT_TIMESTAMP)
        WHERE old_store.partnerId = legacy_partner_id AND old_store.active IS TRUE
          AND EXISTS (SELECT 1 FROM darak_storage_store_evidence e WHERE e.storeId = old_store.storeId);
    END IF;

    -- The cafe is only the exact named venue at its official address and cafe business category.
    IF cafe_partner_id IS NOT NULL THEN
    UPDATE store cafe_store SET partnerId = cafe_partner_id
    WHERE cafe_store.active IS TRUE
      AND regexp_replace(lower(COALESCE(cafe_store.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') = '다락'
      AND regexp_replace(lower(COALESCE(NULLIF(cafe_store.roadAddress, ''), cafe_store.address, '')),
                         '[^가-힣a-z0-9]+', '', 'g')
          IN ('인천중구신포로23번길104', '인천광역시중구신포로23번길104')
      AND (
          strpos(regexp_replace(lower(COALESCE(cafe_store.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '카페') > 0
          OR strpos(regexp_replace(lower(COALESCE(cafe_store.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '커피숍') > 0
          OR strpos(regexp_replace(lower(COALESCE(cafe_store.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '커피전문점') > 0
      );

    -- Keep uncertain old rows for audit, but prevent them from appearing as cafe locations.
    UPDATE store old_store
    SET active = FALSE, inactivatedAt = COALESCE(old_store.inactivatedAt, CURRENT_TIMESTAMP)
    WHERE old_store.partnerId = cafe_partner_id AND old_store.active IS TRUE
      AND NOT (
          regexp_replace(lower(COALESCE(old_store.storeName, '')), '[^가-힣a-z0-9]+', '', 'g') = '다락'
          AND regexp_replace(lower(COALESCE(NULLIF(old_store.roadAddress, ''), old_store.address, '')),
                             '[^가-힣a-z0-9]+', '', 'g')
              IN ('인천중구신포로23번길104', '인천광역시중구신포로23번길104')
          AND (
              strpos(regexp_replace(lower(COALESCE(old_store.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '카페') > 0
              OR strpos(regexp_replace(lower(COALESCE(old_store.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '커피숍') > 0
              OR strpos(regexp_replace(lower(COALESCE(old_store.business, '')), '[^가-힣a-z0-9]+', '', 'g'), '커피전문점') > 0
          )
      )
      AND NOT (
          storage_partner_id IS NOT NULL
          AND EXISTS (SELECT 1 FROM darak_storage_store_evidence e WHERE e.storeId = old_store.storeId)
      );
    END IF;

    -- Route existing benefit rows by exact carrier-prefixed source key; policy/evidence IDs stay intact.
    CREATE TEMP TABLE darak_benefit_routes ON COMMIT DROP AS
    SELECT DISTINCT policy.benefitId,
           CASE WHEN policy.sourceKey = 'LGU:local530' THEN cafe_partner_id ELSE storage_partner_id END AS target_partner_id
    FROM benefitCarrierPolicy policy
    WHERE policy.sourceKey IN ('SKT:5209할인형', 'SKT:5209적립형', 'KT:c22142', 'LGU:711080', 'LGU:local530');

    CREATE TEMP TABLE darak_source_partner_ids (partner_id BIGINT PRIMARY KEY) ON COMMIT DROP;
    INSERT INTO darak_source_partner_ids(partner_id)
    SELECT DISTINCT b.partnerId
    FROM benefit b
    JOIN benefitCarrierPolicy policy ON policy.benefitId = b.benefitId
    WHERE policy.sourceKey IN ('SKT:5209할인형', 'SKT:5209적립형', 'KT:c22142', 'LGU:711080', 'LGU:local530')
    ON CONFLICT DO NOTHING;
    IF to_regclass('carrierPartnerIdentity') IS NOT NULL THEN
        EXECUTE 'INSERT INTO darak_source_partner_ids(partner_id) SELECT DISTINCT partnerId FROM carrierPartnerIdentity WHERE (carrier = ''SKT'' AND sourcePartnerId = ''5209'') OR (carrier = ''KT'' AND sourcePartnerId = ''C22:142'') OR (carrier = ''LGU'' AND sourcePartnerId IN (''711080'', ''530'')) ON CONFLICT DO NOTHING';
    END IF;

    IF EXISTS (
        SELECT benefitId FROM darak_benefit_routes
        GROUP BY benefitId HAVING count(DISTINCT target_partner_id) > 1
    ) THEN
        RAISE EXCEPTION 'A Darak benefit source key maps to both storage and cafe';
    END IF;
    IF EXISTS (SELECT 1 FROM darak_benefit_routes WHERE target_partner_id IS NULL) THEN
        RAISE EXCEPTION 'An exact storage source exists but no storage target was created';
    END IF;

    -- Archive only inactive target collisions; fail rather than merge two current benefits.
    UPDATE benefit old_benefit
    SET canonicalKey = old_benefit.canonicalKey || ':archived:' || old_benefit.benefitId
    WHERE storage_partner_id IS NOT NULL
      AND old_benefit.partnerId = storage_partner_id
      AND old_benefit.canonicalKey IS NOT NULL
      AND NOT EXISTS (
          SELECT 1 FROM benefitCarrierPolicy old_policy
          WHERE old_policy.benefitId = old_benefit.benefitId AND old_policy.active IS TRUE
      )
      AND EXISTS (
          SELECT 1 FROM darak_benefit_routes route
          JOIN benefit moved_benefit ON moved_benefit.benefitId = route.benefitId
          WHERE route.target_partner_id = storage_partner_id
            AND regexp_replace(moved_benefit.canonicalKey, '^[^:]+:', storage_partner_id::text || ':')
                = old_benefit.canonicalKey
            AND moved_benefit.benefitId <> old_benefit.benefitId
      );
    IF EXISTS (
        SELECT 1
        FROM benefit old_benefit
        JOIN darak_benefit_routes route ON route.target_partner_id = storage_partner_id
        JOIN benefit moved_benefit ON moved_benefit.benefitId = route.benefitId
        WHERE storage_partner_id IS NOT NULL
          AND old_benefit.partnerId = storage_partner_id
          AND old_benefit.benefitId <> moved_benefit.benefitId
          AND old_benefit.canonicalKey = regexp_replace(
              moved_benefit.canonicalKey, '^[^:]+:', storage_partner_id::text || ':')
          AND EXISTS (
              SELECT 1 FROM benefitCarrierPolicy active_policy
              WHERE active_policy.benefitId = old_benefit.benefitId AND active_policy.active IS TRUE
          )
          AND EXISTS (
              SELECT 1 FROM benefitCarrierPolicy active_policy
              WHERE active_policy.benefitId = moved_benefit.benefitId AND active_policy.active IS TRUE
          )
    ) THEN
        RAISE EXCEPTION 'Multiple current storage benefits share a canonical key';
    END IF;

    UPDATE benefit b
    SET partnerId = route.target_partner_id,
        canonicalKey = CASE WHEN b.canonicalKey IS NULL THEN NULL
            ELSE regexp_replace(b.canonicalKey, '^[^:]+:', route.target_partner_id::text || ':') END
    FROM (SELECT DISTINCT benefitId, target_partner_id FROM darak_benefit_routes) route
    WHERE b.benefitId = route.benefitId;

    IF to_regclass('benefitUsageRecord') IS NOT NULL THEN
        UPDATE benefitUsageRecord usage
        SET partnerId = route.target_partner_id
        FROM (SELECT DISTINCT benefitId, target_partner_id FROM darak_benefit_routes) route
        WHERE usage.benefitId = route.benefitId
          AND usage.partnerId IS DISTINCT FROM route.target_partner_id;
    END IF;
    IF storage_partner_id IS NOT NULL AND to_regclass('carrierPartnerIdentity') IS NOT NULL THEN
        UPDATE carrierPartnerIdentity
        SET partnerId = storage_partner_id
        WHERE (carrier = 'SKT' AND sourcePartnerId = '5209')
           OR (carrier = 'KT' AND sourcePartnerId = 'C22:142')
           OR (carrier = 'LGU' AND sourcePartnerId = '711080');
    END IF;
    IF cafe_partner_id IS NOT NULL AND to_regclass('carrierPartnerIdentity') IS NOT NULL THEN
        UPDATE carrierPartnerIdentity
        SET partnerId = cafe_partner_id
        WHERE carrier = 'LGU' AND sourcePartnerId = '530';
    END IF;
    IF storage_partner_id IS NOT NULL AND to_regclass('partneralias') IS NOT NULL THEN
        IF EXISTS (
            SELECT 1 FROM partneralias
            WHERE normalizedAlias = '미니창고다락'
              AND partnerId IS DISTINCT FROM storage_partner_id
              AND partnerId IS DISTINCT FROM cafe_partner_id
              AND partnerId IS DISTINCT FROM legacy_partner_id
              AND NOT EXISTS (
                  SELECT 1 FROM darak_source_partner_ids owner
                  WHERE owner.partner_id = partneralias.partnerId
              )
        ) THEN
            RAISE EXCEPTION '미니창고 다락 alias is linked to another partner';
        END IF;
        UPDATE partneralias SET partnerId = storage_partner_id
        WHERE normalizedAlias = '미니창고다락'
          AND partnerId IS DISTINCT FROM storage_partner_id
          AND (
              partnerId IS NOT DISTINCT FROM cafe_partner_id
              OR partnerId IS NOT DISTINCT FROM legacy_partner_id
              OR partnerId IN (SELECT partner_id FROM darak_source_partner_ids)
          );
    END IF;
    IF to_regclass('benefit_cache_refresh') IS NOT NULL THEN
        INSERT INTO benefit_cache_refresh(partner_id)
        SELECT DISTINCT partner_id
        FROM (VALUES (storage_partner_id), (cafe_partner_id)) AS target(partner_id)
        WHERE partner_id IS NOT NULL
        ON CONFLICT (partner_id) DO UPDATE SET changed_at = clock_timestamp();
    END IF;

    UPDATE partner SET category = '푸드' WHERE partnerId = cafe_partner_id;
    IF storage_partner_id IS NOT NULL THEN
        UPDATE partner SET category = '생활/편의' WHERE partnerId = storage_partner_id;
    END IF;
END $$;
