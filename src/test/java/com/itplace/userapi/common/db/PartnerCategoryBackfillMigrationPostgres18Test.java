package com.itplace.userapi.common.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PartnerCategoryBackfillMigrationPostgres18Test {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18-alpine");

    @Test
    void backfillsOnlyNullPartnersWithOneFullyMappedActiveCategory() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            createSchema(statement);
            statement.execute("""
                    INSERT INTO partner (partnerId, category) VALUES
                      (1,NULL),(2,NULL),(3,NULL),(4,NULL),(5,NULL),(6,NULL),(7,NULL),
                      (8,'쇼핑'),(9,NULL),(10,NULL),(11,NULL),(12,NULL),(13,NULL),(14,NULL),(15,NULL),(18,NULL);
                    INSERT INTO benefit (benefitId, partnerId, active) VALUES
                      (1,1,true),(2,2,true),(3,3,true),(4,4,true),(5,5,true),(6,6,true),(7,7,true),
                      (8,8,true),(9,9,true),(10,10,true),(11,11,true),(12,12,false),(13,13,true),
                      (14,14,true),(15,15,true),(16,11,true),(17,14,true),(18,18,true),(19,18,true);
                    INSERT INTO benefitCarrierPolicy
                      (benefitCarrierPolicyId, benefitId, carrier, active, sourceCategory) VALUES
                      (1,1,'SKT',true,'카페/아이스크림'),
                      (2,2,'SKT',true,'피자/치킨'),
                      (3,3,'SKT',true,'여행'),
                      (4,4,'SKT',true,'영화/공연/전시'),
                      (5,5,'SKT',true,'콘텐츠'),
                      (6,6,'SKT',true,'금융/통신'),
                      (7,7,'SKT',true,'반려동물'),
                      (8,8,'SKT',true,'카페/아이스크림'),
                      (9,9,'SKT',true,'등록되지 않은 분류'),
                      (10,10,'SKT',true,NULL),
                      (11,11,'SKT',true,'여행'),
                      (12,12,'SKT',true,'여행'),
                      (13,13,'SKT',false,'여행'),
                      (14,14,'SKT',true,'여행'),
                      (15,15,'SKT',true,'비활성분류'),
                      (16,11,'SKT',true,'금융/통신'),
                      (17,14,'SKT',true,'등록되지 않은 분류'),
                      (18,18,'SKT',true,'여행'),
                      (19,18,'SKT',true,'비활성분류');
                    """);

            runMigration(statement);

            assertCategory(statement, 1, "푸드");
            assertCategory(statement, 2, "푸드");
            assertCategory(statement, 3, "여행/교통");
            assertCategory(statement, 4, "문화/여가");
            assertCategory(statement, 5, "문화/여가");
            assertCategory(statement, 6, "생활/편의");
            assertCategory(statement, 7, "생활/편의");
            assertCategory(statement, 8, "쇼핑"); // Existing manual classifications are immutable.
            for (long id : new long[]{9, 10, 11, 12, 13, 14, 15, 18}) assertCategory(statement, id, null);

            assertThat(value(statement, "SELECT count(*) FROM partner_category_alias WHERE carrier_code='SKT'"))
                    .isEqualTo("7");
            assertThat(value(statement, """
                    SELECT count(*) FROM (
                      SELECT upper(btrim(source_label))
                      FROM partner_category_alias WHERE carrier_code='SKT'
                      GROUP BY upper(btrim(source_label))
                    ) normalized
                    """)).isEqualTo("7");
            connection.rollback();
        }
    }

    @Test
    void preservesAnExistingNormalizedAliasAndItsMeaningOnRerun() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            createSchema(statement);
            statement.execute("""
                    INSERT INTO partner_category_alias (carrier_code, source_label, category_code)
                    VALUES ('SKT',' 카페/아이스크림 ','문화/여가');
                    INSERT INTO partner (partnerId, category) VALUES (1,NULL);
                    INSERT INTO benefit (benefitId, partnerId, active) VALUES (1,1,true);
                    INSERT INTO benefitCarrierPolicy
                      (benefitCarrierPolicyId, benefitId, carrier, active, sourceCategory)
                    VALUES (1,1,'SKT',true,'카페/아이스크림');
                    """);

            runMigration(statement);
            runMigration(statement);

            assertThat(value(statement, """
                    SELECT count(*) FROM partner_category_alias
                    WHERE carrier_code='SKT'
                      AND upper(btrim(source_label))=upper(btrim('카페/아이스크림'))
                    """)).isEqualTo("1");
            assertThat(value(statement, """
                    SELECT category FROM partner WHERE partnerId=1
                    """)).isEqualTo("문화/여가");
            assertThat(value(statement, """
                    SELECT count(*) FROM partner_category_alias WHERE carrier_code='SKT'
                    """)).isEqualTo("7");
            connection.rollback();
        }
    }

    private static void createSchema(Statement statement) throws SQLException {
        statement.execute("""
                CREATE TABLE partner_category (
                    code VARCHAR(50) PRIMARY KEY,
                    label TEXT NOT NULL,
                    active BOOLEAN NOT NULL DEFAULT TRUE
                );
                INSERT INTO partner_category (code, label, active) VALUES
                  ('푸드','음식·카페',true),('여행/교통','여행·교통',true),
                  ('문화/여가','문화·여가',true),('생활/편의','생활·편의',true),
                  ('쇼핑','쇼핑',true),('비활성분류','과거 분류',false);
                CREATE TABLE partner_category_alias (
                    carrier_code VARCHAR(10) NOT NULL CHECK (carrier_code IN ('SKT','KT','LGU')),
                    source_label VARCHAR(100) NOT NULL CHECK (btrim(source_label) <> ''),
                    category_code VARCHAR(50) NOT NULL REFERENCES partner_category(code),
                    PRIMARY KEY (carrier_code, source_label)
                );
                CREATE UNIQUE INDEX uq_category_alias_normalized
                    ON partner_category_alias (carrier_code, upper(btrim(source_label)));
                CREATE TABLE partner (
                    partnerId BIGINT PRIMARY KEY,
                    category VARCHAR(50) REFERENCES partner_category(code)
                );
                CREATE TABLE benefit (
                    benefitId BIGINT PRIMARY KEY,
                    partnerId BIGINT NOT NULL REFERENCES partner(partnerId),
                    active BOOLEAN
                );
                CREATE TABLE benefitCarrierPolicy (
                    benefitCarrierPolicyId BIGINT PRIMARY KEY,
                    benefitId BIGINT NOT NULL REFERENCES benefit(benefitId),
                    carrier VARCHAR(10) NOT NULL,
                    active BOOLEAN,
                    sourceCategory VARCHAR(100)
                );
                """);
    }

    private static void runMigration(Statement statement) throws SQLException, IOException {
        try (var stream = PartnerCategoryBackfillMigrationPostgres18Test.class
                .getResourceAsStream("/db/migration/V20261130_0001__restore_partner_category_from_active_sources.sql")) {
            if (stream == null) throw new IOException("Missing partner category backfill migration");
            statement.execute(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static void assertCategory(Statement statement, long partnerId, String expected) throws SQLException {
        assertThat(value(statement, "SELECT category FROM partner WHERE partnerId=" + partnerId))
                .isEqualTo(expected);
    }

    private static String value(Statement statement, String query) throws SQLException {
        try (var result = statement.executeQuery(query)) {
            if (!result.next()) throw new SQLException("Query returned no rows: " + query);
            return result.getString(1);
        }
    }
}
