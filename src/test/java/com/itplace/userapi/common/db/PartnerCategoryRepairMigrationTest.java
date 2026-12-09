package com.itplace.userapi.common.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class PartnerCategoryRepairMigrationTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    private JdbcTemplate jdbc;
    private DataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS benefitcarrierpolicy, benefit, partner_category_alias, partner_category, partner CASCADE");
        jdbc.execute("CREATE TABLE partner (partnerid bigint PRIMARY KEY, partnername varchar(100), category varchar(50))");
        jdbc.execute("CREATE TABLE partner_category (code varchar(50) PRIMARY KEY, active boolean NOT NULL)");
        jdbc.execute("CREATE TABLE partner_category_alias (carrier_code varchar(10), source_label varchar(100), category_code varchar(50), PRIMARY KEY (carrier_code, source_label))");
        jdbc.execute("CREATE TABLE benefit (benefitid bigint PRIMARY KEY, partnerid bigint NOT NULL, active boolean NOT NULL DEFAULT true)");
        jdbc.execute("CREATE TABLE benefitcarrierpolicy (benefitid bigint NOT NULL, carrier varchar(10) NOT NULL, " +
                "sourcecategory varchar(100), sourcekey varchar(100), sourceurl varchar(512), active boolean NOT NULL DEFAULT true)");
        jdbc.update("INSERT INTO partner_category VALUES " +
                "('푸드', true), ('문화/여가', true), ('여행/교통', true), ('뷰티/건강', true), ('비활성', false)");
        jdbc.update("INSERT INTO partner_category_alias VALUES ('SKT', '카페', '푸드'), ('SKT', '영화', '문화/여가'), ('SKT', '푸드', '푸드'), ('SKT', '중단', '비활성')");
        jdbc.update("INSERT INTO partner VALUES " +
                "(1, null, null), (2, null, null), (3, null, null), (4, null, null), " +
                "(5, null, '문화/여가'), (6, null, null), (7, null, null), " +
                "(14, null, null), (8, 'FLO', null), (9, '엔제리너스', null), (10, 'bhc', null), " +
                "(11, '제주항공', null), (12, 'bhc extra', null), (13, 'FLO', '푸드'), (27, 'official-id-override', null)");
        jdbc.update("INSERT INTO benefit VALUES (11, 1), (12, 2), (13, 3), (14, 3), (15, 4), (16, 5), (17, 6), (18, 7), (19, 14)");
        jdbc.update("INSERT INTO benefitcarrierpolicy (benefitid, carrier, sourcecategory) VALUES " +
                "(11, 'SKT', ' 카페 '), (12, 'SKT', '푸드'), (13, 'SKT', '카페'), " +
                "(14, 'SKT', '영화'), (15, 'SKT', '서울'), (16, 'SKT', '카페'), " +
                "(17, 'SKT', '푸드'), (18, 'SKT', '중단'), (19, 'SKT', '콘텐츠')");
        jdbc.update("INSERT INTO partner VALUES (20, 'unrelated-name', null), (21, 'mismatched-key', null), " +
                "(22, 'other-host', null), (23, 'existing-source-label', null), (24, 'unknown-source-id', null), " +
                "(25, 'already-categorized', '문화/여가'), (26, 'conflicting-official-categories', null)");
        jdbc.update("INSERT INTO benefit VALUES (20, 20), (21, 21), (22, 22), (23, 23), (24, 24), (25, 25), (30, 26), (31, 26), (32, 27)");
        jdbc.update("INSERT INTO benefitcarrierpolicy (benefitid, carrier, sourcecategory, sourcekey, sourceurl) VALUES " +
                "(20, 'SKT', null, 'SKT:774할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=774'), " +
                "(21, 'SKT', null, 'SKT:775할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=774'), " +
                "(22, 'SKT', null, 'SKT:887할인형', 'https://example.test/mps/pc-bff/benefitbrand/detail.do?brandId=887'), " +
                "(23, 'SKT', 'manual-source-label', 'SKT:887할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=887'), " +
                "(24, 'SKT', null, 'SKT:99999할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=99999'), " +
                "(25, 'SKT', null, 'SKT:887할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=887'), " +
                "(30, 'SKT', null, 'SKT:774할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=774'), " +
                "(31, 'SKT', null, 'SKT:5814할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5814'), " +
                "(32, 'SKT', null, 'SKT:772할인형', 'https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=772')");
    }

    @Test
    void repairsOnlyNullCategoriesWithOneActiveDirectOrAliasMapping() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                    "db/migration/V20261102_0001__restore_partner_categories_from_source_labels.sql"));
            connection.commit();
        }

        assertThat(category(1)).isEqualTo("푸드");
        assertThat(category(2)).isEqualTo("푸드");
        assertThat(category(3)).isNull();
        assertThat(category(4)).isNull();
        assertThat(category(5)).isEqualTo("문화/여가");
        assertThat(category(6)).isEqualTo("푸드");
        assertThat(category(7)).isNull();
        assertThat(category(14)).isEqualTo("문화/여가");
    }

    @Test
    void restoresSourceCategoryByMatchingOfficialSourceIdsAndRejectsUnsafeRows() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                    "db/migration/V20261102_0001__restore_partner_categories_from_source_labels.sql"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                    "db/migration/V20261102_0002__repair_categories_from_official_skt_snapshot.sql"));
            connection.commit();
        }

        assertThat(category(20)).isEqualTo("문화/여가");
        assertThat(sourceCategory(20)).isEqualTo("콘텐츠");
        assertThat(category(21)).isNull();
        assertThat(sourceCategory(21)).isNull();
        assertThat(category(22)).isNull();
        assertThat(sourceCategory(22)).isNull();
        assertThat(category(23)).isNull();
        assertThat(sourceCategory(23)).isEqualTo("manual-source-label");
        assertThat(category(24)).isNull();
        assertThat(sourceCategory(24)).isNull();
        assertThat(category(25)).isEqualTo("문화/여가");
        assertThat(sourceCategory(25)).isNull();
        assertThat(category(26)).isNull();
        assertThat(category(27)).isEqualTo("뷰티/건강");
        assertThat(sourceCategory(30)).isEqualTo("콘텐츠");
        assertThat(sourceCategory(31)).isEqualTo("피자/치킨");
        assertThat(sourceCategory(32)).isEqualTo("패션/뷰티");
    }

    private String category(long partnerId) {
        return jdbc.queryForObject("SELECT category FROM partner WHERE partnerid=?", String.class, partnerId);
    }

    private String sourceCategory(long benefitId) {
        return jdbc.queryForObject("SELECT sourcecategory FROM benefitcarrierpolicy WHERE benefitid=?", String.class, benefitId);
    }
}
