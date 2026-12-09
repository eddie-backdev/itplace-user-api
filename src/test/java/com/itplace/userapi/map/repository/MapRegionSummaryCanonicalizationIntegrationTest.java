package com.itplace.userapi.map.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import com.zaxxer.hikari.HikariDataSource;

@Testcontainers
class MapRegionSummaryCanonicalizationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4-alpine").asCompatibleSubstituteFor("postgres"));
    static HikariDataSource source;
    static JdbcTemplate jdbc;

    @BeforeAll
    static void prepare() throws Exception {
        source = new HikariDataSource();
        source.setJdbcUrl(POSTGRES.getJdbcUrl());
        source.setUsername(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        jdbc = new JdbcTemplate(source);
        jdbc.execute("""
                CREATE TABLE map_region_store_summary (
                    aggregation_unit text, region_type text, region_hash text, region_key text,
                    region_name text, category text, store_count bigint
                );
                CREATE TABLE map_region_anchor (
                    region_type text, region_key text, latitude float8, longitude float8
                );
                CREATE TABLE map_store_cluster_region (
                    legal_dong_region_type text, legal_dong_region_key text
                );
                INSERT INTO map_region_store_summary VALUES
                    ('LEGAL_DONG','LEGAL_DONG','a','경기|화성시|영천동','영천동','카페',2),
                    ('LEGAL_DONG','LEGAL_DONG','b','경기|화성시 동탄구|영천동','영천동','카페',3),
                    ('LEGAL_DONG','LEGAL_DONG','c','경기|수원시|능동','능동','카페',2),
                    ('LEGAL_DONG','LEGAL_DONG','d','경기|수원시 동탄구|능동','능동','카페',3),
                    ('LEGAL_DONG','LEGAL_DONG','e','경기|수원시 영통구|능동','능동','카페',4),
                    ('LEGAL_DONG','LEGAL_DONG','f','세종|한솔동|한솔동','한솔동','카페',4),
                    ('LEGAL_DONG','LEGAL_DONG','g','세종|세종특별자치시|한솔동','한솔동','카페',6);
                INSERT INTO map_region_anchor VALUES
                    ('LEGAL_DONG','경기|화성시|영천동',37.1,127.1),
                    ('LEGAL_DONG','경기|화성시 동탄구|영천동',37.3,127.3),
                    ('LEGAL_DONG','경기|수원시|능동',37.4,127.4),
                    ('LEGAL_DONG','경기|수원시 동탄구|능동',37.5,127.5),
                    ('LEGAL_DONG','경기|수원시 영통구|능동',37.6,127.6),
                    ('LEGAL_DONG','세종|한솔동|한솔동',36.4,127.4),
                    ('LEGAL_DONG','세종|세종특별자치시|한솔동',36.6,127.6);
                INSERT INTO map_store_cluster_region VALUES
                    ('LEGAL_DONG','경기|화성시|영천동'),
                    ('LEGAL_DONG','경기|화성시 동탄구|영천동'),
                    ('LEGAL_DONG','경기|수원시|능동'),
                    ('LEGAL_DONG','경기|수원시 동탄구|능동'),
                    ('LEGAL_DONG','경기|수원시 영통구|능동'),
                    ('LEGAL_DONG','세종|한솔동|한솔동'),
                    ('LEGAL_DONG','세종|세종특별자치시|한솔동');
                """);
        ScriptUtils.executeSqlScript(source.getConnection(), new ClassPathResource(
                "db/migration/V20261208_0001__canonicalize_map_region_summary.sql"));
    }

    @Test
    void mergesOnlyUniquelyResolvedParentsAndUsesCountWeightedRepresentativePoint() {
        List<Map<String, Object>> hexseong = jdbc.queryForList("""
                SELECT region_key, store_count, latitude, longitude
                FROM map_region_store_summary_canonical
                WHERE region_key LIKE '경기|화성시%|영천동'
                """);
        assertThat(hexseong).singleElement().satisfies(row -> {
            assertThat(row.get("region_key")).isEqualTo("경기|화성시 동탄구|영천동");
            assertThat(row.get("store_count")).isEqualTo(5L);
            assertThat((Double) row.get("latitude")).isCloseTo(37.22, org.assertj.core.data.Offset.offset(0.000001));
            assertThat((Double) row.get("longitude")).isCloseTo(127.22, org.assertj.core.data.Offset.offset(0.000001));
        });

        assertThat(jdbc.queryForList("""
                SELECT region_key, store_count FROM map_region_store_summary_canonical
                WHERE region_key LIKE '경기|수원시%|능동' ORDER BY region_key
                """))
                .extracting(row -> row.get("region_key"))
                .containsExactly("경기|수원시 동탄구|능동", "경기|수원시 영통구|능동", "경기|수원시|능동");

        assertThat(jdbc.queryForList("""
                SELECT region_key, store_count FROM map_region_store_summary_canonical
                WHERE region_key LIKE '세종|%|한솔동'
                """))
                .singleElement().satisfies(row -> {
                    assertThat(row.get("region_key")).isEqualTo("세종|세종특별자치시|한솔동");
                    assertThat(row.get("store_count")).isEqualTo(10L);
                });
    }
}
