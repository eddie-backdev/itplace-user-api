package com.itplace.userapi.common.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class DarakPartnerSplitMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4-alpine").asCompatibleSubstituteFor("postgres"));

    @Test
    void splitsOnlyVerifiedRowsAndPreservesCarrierAndUserHistory() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            createSchema(statement);
            seedPopulatedState(statement);

            runMigration(statement, "/db/migration/V20261207_0001__split_darak_storage_and_cafe.sql");
            runMigration(statement, "/db/migration/V20261207_0002__darak_map_read_evidence.sql");

            assertThat(value(statement, "SELECT partnerId FROM benefit WHERE benefitId=299")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM benefit WHERE benefitId=300")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM benefit WHERE benefitId=594")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM benefit WHERE benefitId=847")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM benefit WHERE benefitId=925")).isEqualTo("8");
            assertThat(value(statement, "SELECT canonicalKey FROM benefit WHERE benefitId=847"))
                    .isEqualTo("183:미니창고다락lgu멤버십");
            assertThat(value(statement, "SELECT canonicalKey FROM benefit WHERE benefitId=720"))
                    .isEqualTo("183:미니창고다락lgu멤버십:archived:720");
            assertThat(value(statement, "SELECT sourceKey FROM benefitCarrierPolicy WHERE benefitId=847"))
                    .isEqualTo("LGU:711080");
            assertThat(value(statement, "SELECT count(*) FROM benefitCarrierPolicy WHERE benefitId=720 AND active IS FALSE"))
                    .isEqualTo("1");

            assertThat(value(statement, "SELECT category FROM partner WHERE partnerId=8")).isEqualTo("푸드");
            assertThat(value(statement, "SELECT category FROM partner WHERE partnerId=183")).isEqualTo("생활/편의");
            assertThat(value(statement, "SELECT partnerId FROM carrierPartnerIdentity WHERE carrier='SKT'"))
                    .isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM carrierPartnerIdentity WHERE carrier='KT'"))
                    .isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM carrierPartnerIdentity WHERE carrier='LGU' AND sourcePartnerId='711080'"))
                    .isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM carrierPartnerIdentity WHERE carrier='LGU' AND sourcePartnerId='530'"))
                    .isEqualTo("8");
            assertThat(value(statement, "SELECT partnerId FROM partneralias WHERE normalizedAlias='미니창고다락'"))
                    .isEqualTo("183");

            assertThat(value(statement, "SELECT partnerId FROM benefitUsageRecord WHERE recordId=1")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerName || ':' || partnerImage FROM benefitUsageRecord WHERE recordId=1"))
                    .isEqualTo("다락:https://images.example.test/dalock.png");
            assertThat(value(statement, "SELECT count(*) FROM favorite WHERE benefitId=847 AND userId=7"))
                    .isEqualTo("1");
            assertThat(value(statement, "SELECT count(*) FROM benefit_cache_refresh WHERE partner_id IN (8,183)"))
                    .isEqualTo("2");

            assertThat(value(statement, "SELECT partnerId FROM store WHERE storeId=10")).isEqualTo("8");
            assertThat(booleanValue(statement, "SELECT active FROM store WHERE storeId=10")).isFalse();
            assertThat(value(statement, "SELECT partnerId FROM store WHERE storeId=11")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM store WHERE storeId=12")).isEqualTo("183");
            assertThat(value(statement, "SELECT partnerId FROM store WHERE storeId=13")).isEqualTo("8");
            assertThat(value(statement, "SELECT count(*) FROM store WHERE storeId IN (14,15,16,17) AND active IS TRUE"))
                    .isEqualTo("0");
            assertThat(value(statement, "SELECT count(*) FROM store")).isEqualTo("9");

            assertThat(booleanValue(statement, "SELECT map_store_partner_matches('다락송도센텀점', '서비스산업보관저장무인보관함다락', '미니창고다락', '')"))
                    .isTrue();
            assertThat(booleanValue(statement, "SELECT map_store_partner_matches('다락이삿짐보관', '서비스보관', '미니창고다락', '')"))
                    .isFalse();
            assertThat(booleanValue(statement, "SELECT map_store_partner_matches('가구다락창고', '서비스보관', '미니창고다락', '')"))
                    .isFalse();
            assertThat(booleanValue(statement, "SELECT map_store_partner_matches('다락옆카페', '음식점카페', '다락', '인천중구신포로23번길104')"))
                    .isFalse();
            assertThat(booleanValue(statement, "SELECT map_store_partner_matches('다락', '음식점카페', '다락', '인천중구신포로23번길104')"))
                    .isTrue();
            assertThat(value(statement, "SELECT sum(store_count) FROM map_region_store_summary WHERE aggregation_unit='CITY'"))
                    .isEqualTo("4");

            connection.rollback();
        }
    }

    @Test
    void leavesUnrelatedCatalogUntouchedWithoutDarakEvidence() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            createSchema(statement);
            statement.execute("INSERT INTO partner (partnerId, partnerName, image, category) VALUES (8, '다락', NULL, NULL)");

            runMigration(statement, "/db/migration/V20261207_0001__split_darak_storage_and_cafe.sql");
            runMigration(statement, "/db/migration/V20261207_0002__darak_map_read_evidence.sql");

            assertThat(value(statement, "SELECT count(*) FROM partner")).isEqualTo("1");
            assertThat(value(statement, "SELECT partnerName || ':' || COALESCE(category,'') FROM partner WHERE partnerId=8"))
                    .isEqualTo("다락:");
            assertThat(booleanValue(statement, "SELECT to_regclass('map_region_store_summary') IS NOT NULL"))
                    .isTrue();
            connection.rollback();
        }
    }

    private static void createSchema(Statement statement) throws SQLException {
        statement.execute("CREATE EXTENSION IF NOT EXISTS postgis");
        statement.execute("""
                CREATE FUNCTION map_normalize_name(value text) RETURNS text
                LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
                    SELECT regexp_replace(lower(COALESCE(value, '')), '[^가-힣a-z0-9]+', '', 'g')
                $$;
                CREATE FUNCTION map_store_partner_matches(store_name text, business_name text, partner_name text)
                RETURNS boolean LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
                    SELECT COALESCE(partner_name <> '' AND strpos(store_name, partner_name) > 0, FALSE)
                $$;
                CREATE TABLE partner (
                    partnerId BIGINT PRIMARY KEY,
                    partnerName VARCHAR(255), image VARCHAR(512), category VARCHAR(50),
                    mapNormalizedName text GENERATED ALWAYS AS (map_normalize_name(partnerName)) STORED
                );
                CREATE TABLE store (
                    storeId BIGINT PRIMARY KEY,
                    partnerId BIGINT NOT NULL REFERENCES partner(partnerId),
                    storeName VARCHAR(255), business VARCHAR(512), roadAddress VARCHAR(512), address VARCHAR(512),
                    active BOOLEAN NOT NULL DEFAULT TRUE, inactivatedAt TIMESTAMP, sourcePlaceId VARCHAR(128),
                    location geometry(Point,4326),
                    mapNormalizedName text GENERATED ALWAYS AS (map_normalize_name(storeName)) STORED,
                    mapNormalizedBusiness text GENERATED ALWAYS AS (map_normalize_name(business)) STORED
                );
                CREATE TABLE benefit (
                    benefitId BIGINT PRIMARY KEY, partnerId BIGINT NOT NULL REFERENCES partner(partnerId),
                    canonicalKey VARCHAR(512), active BOOLEAN NOT NULL DEFAULT TRUE
                );
                CREATE TABLE benefitCarrierPolicy (
                    benefitCarrierPolicyId BIGINT PRIMARY KEY,
                    benefitId BIGINT NOT NULL REFERENCES benefit(benefitId),
                    carrier VARCHAR(10) NOT NULL, sourceKey VARCHAR(512) NOT NULL, active BOOLEAN NOT NULL
                );
                CREATE TABLE carrierPartnerIdentity (
                    carrierPartnerIdentityId BIGINT PRIMARY KEY, carrier VARCHAR(10) NOT NULL,
                    sourcePartnerId VARCHAR(160) NOT NULL, partnerId BIGINT NOT NULL REFERENCES partner(partnerId),
                    lastSeenName VARCHAR(255) NOT NULL
                );
                CREATE TABLE partneralias (
                    partneraliasid BIGINT PRIMARY KEY, partnerId BIGINT NOT NULL REFERENCES partner(partnerId),
                    aliasName VARCHAR(255) NOT NULL, normalizedAlias VARCHAR(255) NOT NULL UNIQUE, source VARCHAR(20) NOT NULL
                );
                CREATE TABLE benefitUsageRecord (
                    recordId BIGINT PRIMARY KEY, benefitId BIGINT NOT NULL, partnerId BIGINT NOT NULL,
                    partnerName VARCHAR(255) NOT NULL, partnerImage VARCHAR(512), benefitName VARCHAR(512) NOT NULL
                );
                CREATE TABLE favorite (benefitId BIGINT NOT NULL, userId BIGINT NOT NULL, PRIMARY KEY (benefitId,userId));
                CREATE TABLE benefit_cache_refresh (
                    partner_id BIGINT PRIMARY KEY, changed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
                );
                CREATE TABLE map_store_cluster_region (
                    store_id BIGINT PRIMARY KEY,
                    city_region_key VARCHAR(300), city_region_name VARCHAR(100), city_region_hash CHAR(32),
                    town_region_type VARCHAR(20), town_region_key VARCHAR(300), town_region_name VARCHAR(100), town_region_hash CHAR(32),
                    legal_dong_region_type VARCHAR(20), legal_dong_region_key VARCHAR(300), legal_dong_region_name VARCHAR(100), legal_dong_region_hash CHAR(32)
                );
                CREATE TABLE map_region_store_summary_state (singleton BOOLEAN PRIMARY KEY, last_refreshed_at TIMESTAMP);
                INSERT INTO map_region_store_summary_state VALUES (TRUE, NULL);
                CREATE MATERIALIZED VIEW map_region_store_summary AS
                    SELECT 'CITY'::VARCHAR(20) AS aggregation_unit, 'CITY'::VARCHAR(20) AS region_type,
                           ''::CHAR(32) AS region_hash, ''::VARCHAR(300) AS region_key,
                           ''::VARCHAR(100) AS region_name, ''::TEXT AS category, 0::BIGINT AS store_count
                    WHERE FALSE;
                CREATE UNIQUE INDEX uq_map_region_store_summary_lookup
                    ON map_region_store_summary (aggregation_unit, region_type, region_hash, category);
                CREATE INDEX idx_map_region_store_summary_cluster_lookup
                    ON map_region_store_summary (aggregation_unit, category, region_type, region_key)
                    INCLUDE (region_hash, region_name, store_count);
                """);
    }

    private static void seedPopulatedState(Statement statement) throws SQLException {
        statement.execute("""
                INSERT INTO partner (partnerId, partnerName, image, category) VALUES
                    (8, '다락', 'https://images.example.test/dalock.png', '생활/편의'),
                    (183, '미니창고 다락', 'https://images.example.test/dalock.png', '생활/편의');
                INSERT INTO partneralias VALUES (15, 8, '미니창고 다락', '미니창고다락', 'CRAWLER');
                INSERT INTO carrierPartnerIdentity VALUES
                    (1, 'SKT', '5209', 8, '미니창고 다락'),
                    (2, 'KT', 'C22:142', 8, '다락'),
                    (3, 'LGU', '711080', 8, '미니창고 다락'),
                    (4, 'LGU', '530', 8, '다락');
                INSERT INTO benefit (benefitId, partnerId, canonicalKey, active) VALUES
                    (299, 8, '8:미니창고다락할인형', TRUE),
                    (300, 8, '8:미니창고다락적립형', TRUE),
                    (594, 8, '8:다락kt멤버십', TRUE),
                    (847, 8, '8:미니창고다락lgu멤버십', TRUE),
                    (925, 8, '8:다락우리동네멤버십', TRUE),
                    (720, 183, '183:미니창고다락lgu멤버십', TRUE);
                INSERT INTO benefitCarrierPolicy VALUES
                    (1, 299, 'SKT', 'SKT:5209할인형', TRUE),
                    (2, 300, 'SKT', 'SKT:5209적립형', TRUE),
                    (3, 594, 'KT', 'KT:c22142', TRUE),
                    (4, 847, 'LGU', 'LGU:711080', TRUE),
                    (5, 925, 'LGU', 'LGU:local530', TRUE),
                    (6, 720, 'LGU', 'LGU:미니창고다락', FALSE);
                INSERT INTO benefitUsageRecord VALUES
                    (1, 847, 8, '다락', 'https://images.example.test/dalock.png', '미니창고 다락 LGU 멤버십');
                INSERT INTO favorite VALUES (847, 7);
                INSERT INTO store (storeId, partnerId, storeName, business, roadAddress, address, active, location) VALUES
                    (100, 183, '다락 송도센텀점', '서비스,산업 > 보관,저장 > 무인보관함 > 다락', '서울 송파구 센텀로 1', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326)),
                    (10, 8, '다락 송도센텀점', '서비스,산업 > 보관,저장 > 무인보관함 > 다락', '서울 송파구 센텀로 1', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326)),
                    (11, 8, '다락 상동역점', '서비스,산업 > 보관,저장 > 무인보관함 > 다락', '서울 강남구 테헤란로 1', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326)),
                    (12, 8, '다락 독산현대지식산업센터', '서비스,산업 > 보관,저장 > 무인보관함 > 다락', '서울 금천구 가산로 2', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326)),
                    (13, 8, '다락', '음식점 > 카페', '', '인천 중구 신포로23번길 104', TRUE, ST_SetSRID(ST_MakePoint(126,37),4326)),
                    (14, 8, '다락옆카페', '음식점 > 카페', '인천 중구 신포로23번길 104', '', TRUE, ST_SetSRID(ST_MakePoint(126,37),4326)),
                    (15, 8, '다락이삿짐보관', '서비스 > 보관', '서울 강남구 다른길 3', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326)),
                    (16, 8, '가구다락창고', '서비스 > 보관', '서울 강남구 다른길 4', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326)),
                    (17, 8, '다락', '음식점 > 카페', '서울 강남구 다른길 5', '', TRUE, ST_SetSRID(ST_MakePoint(127,37),4326));
                INSERT INTO map_store_cluster_region VALUES
                    (100, '서울','서울',MD5('서울'),'TOWN','서울|송파','송파',MD5('서울|송파'),'LEGAL_DONG','서울|송파|잠실','잠실',MD5('서울|송파|잠실')),
                    (10, '서울','서울',MD5('서울'),'TOWN','서울|송파','송파',MD5('서울|송파'),'LEGAL_DONG','서울|송파|잠실','잠실',MD5('서울|송파|잠실')),
                    (11, '서울','서울',MD5('서울'),'TOWN','서울|강남','강남',MD5('서울|강남'),'LEGAL_DONG','서울|강남|역삼','역삼',MD5('서울|강남|역삼')),
                    (12, '서울','서울',MD5('서울'),'TOWN','서울|금천','금천',MD5('서울|금천'),'LEGAL_DONG','서울|금천|가산','가산',MD5('서울|금천|가산')),
                    (13, '인천','인천',MD5('인천'),'TOWN','인천|중구','중구',MD5('인천|중구'),'LEGAL_DONG','인천|중구|신포','신포',MD5('인천|중구|신포')),
                    (14, '인천','인천',MD5('인천'),'TOWN','인천|중구','중구',MD5('인천|중구'),'LEGAL_DONG','인천|중구|신포','신포',MD5('인천|중구|신포')),
                    (15, '서울','서울',MD5('서울'),'TOWN','서울|강남','강남',MD5('서울|강남'),'LEGAL_DONG','서울|강남|역삼','역삼',MD5('서울|강남|역삼')),
                    (16, '서울','서울',MD5('서울'),'TOWN','서울|강남','강남',MD5('서울|강남'),'LEGAL_DONG','서울|강남|역삼','역삼',MD5('서울|강남|역삼')),
                    (17, '서울','서울',MD5('서울'),'TOWN','서울|강남','강남',MD5('서울|강남'),'LEGAL_DONG','서울|강남|역삼','역삼',MD5('서울|강남|역삼'));
                """);
    }

    private static void runMigration(Statement statement, String resource) throws Exception {
        try (var stream = DarakPartnerSplitMigrationIntegrationTest.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("Missing migration " + resource);
            statement.execute(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static String value(Statement statement, String query) throws SQLException {
        try (var result = statement.executeQuery(query)) {
            if (!result.next()) throw new SQLException("Query returned no rows: " + query);
            return result.getString(1);
        }
    }

    private static boolean booleanValue(Statement statement, String query) throws SQLException {
        try (var result = statement.executeQuery(query)) {
            if (!result.next()) throw new SQLException("Query returned no rows: " + query);
            return result.getBoolean(1);
        }
    }
}
