package com.itplace.userapi.map.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.map.repository.StorePreviewSingleQueryRepository;
import com.itplace.userapi.map.repository.StorePreviewSql;
import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class StorePreviewSingleQueryIntegrationTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4-alpine").asCompatibleSubstituteFor("postgres"));
    private HikariDataSource pool;
    private CountingDataSource counted;
    private StorePreviewSingleQueryRepository repository;
    private TransactionTemplate transaction;
    private NamedParameterJdbcTemplate named;
    private PartnerBenefitSnapshotStore snapshots;
    private com.itplace.userapi.partner.repository.PartnerRepository partners;
    private PartnerBenefitCacheService benefitSource;
    private org.springframework.transaction.PlatformTransactionManager transactions;
    private org.springframework.data.redis.cache.RedisCacheManager cacheManager;
    private org.springframework.data.redis.connection.RedisStringCommands redisStrings;

    @BeforeEach
    void prepare() throws Exception {
        pool = new HikariDataSource();
        pool.setJdbcUrl(POSTGRES.getJdbcUrl());
        pool.setUsername(POSTGRES.getUsername());
        pool.setPassword(POSTGRES.getPassword());
        pool.setMaximumPoolSize(1);
        counted = new CountingDataSource(pool);
        DataSource source = new LazyConnectionDataSourceProxy(counted);
        repository = new StorePreviewSingleQueryRepository(source);
        transactions = new DataSourceTransactionManager(source);
        transaction = new TransactionTemplate(transactions);
        transaction.setReadOnly(true);
        transaction.setTimeout(5);
        named = new NamedParameterJdbcTemplate(source);
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("""
                DROP TABLE IF EXISTS partner_benefit_payload, store, partner, benefit, benefitCarrierPolicy, carrierTierBenefit;
                DROP FUNCTION IF EXISTS map_store_partner_matches(text,text,text), map_normalize_name(text);
                CREATE TABLE partner (partnerId bigint PRIMARY KEY, partnerName text, category text, image text);
                CREATE TABLE store (storeId bigint PRIMARY KEY, partnerId bigint, storeName text, business text,
                    location geometry(Point,4326), latitude numeric, longitude numeric, active boolean,
                    address text, roadName text, roadAddress text, postCode text, hasCoupon boolean);
                CREATE TABLE benefit (benefitId bigint PRIMARY KEY, partnerId bigint, active boolean,
                    benefitName text, mainCategory text);
                CREATE TABLE benefitCarrierPolicy (benefitCarrierPolicyId bigint PRIMARY KEY, benefitId bigint,
                    active boolean, carrierBenefitName text, membershipOptionType text,
                    sourceOptionLabel text, usageType text, carrier text);
                CREATE TABLE carrierTierBenefit (carrierTierBenefitId bigint PRIMARY KEY,
                    benefitCarrierPolicyId bigint, grade text, context text);
                INSERT INTO partner VALUES (1,'GS25','편의점',NULL),(2,'CU','편의점',NULL),(3,'다락','보관',NULL);
                INSERT INTO store VALUES
                    (1,1,'GS25 first','소매',ST_SetSRID(ST_MakePoint(127,37.500),4326),37.502,127,true,NULL,NULL,NULL,NULL,true),
                    (2,1,'GS25 second','소매',ST_SetSRID(ST_MakePoint(127,37.502),4326),37.500,127,true,NULL,NULL,NULL,NULL,false),
                    (3,2,'CU store','소매',ST_SetSRID(ST_MakePoint(127,37.501),4326),37.501,127,true,NULL,NULL,NULL,NULL,false),
                    (4,3,'다락 요양','요양',ST_SetSRID(ST_MakePoint(127,37.500),4326),37.500,127,true,NULL,NULL,NULL,NULL,false),
                    (5,1,'GS25 inactive','소매',ST_SetSRID(ST_MakePoint(127,37.500),4326),37.500,127,false,NULL,NULL,NULL,NULL,false),
                    (6,1,'GS25 outside','소매',ST_SetSRID(ST_MakePoint(127,37.500),4326),38,127,true,NULL,NULL,NULL,NULL,false);
                INSERT INTO benefit VALUES
                    (10,1,true,'normal','기본 혜택'),(11,1,NULL,'legacy null','VIP 콕'),
                    (12,1,false,'inactive','BASIC_BENEFIT'),(13,1,true,'no policy',NULL),
                    (14,1,true,'inactive policy',NULL),(15,1,true,'zero tiers',NULL),
                    (20,2,true,'other partner',NULL),(30,3,true,'invalid store',NULL);
                INSERT INTO benefitCarrierPolicy VALUES
                    (100,10,true,'normal','UNKNOWN',NULL,'offline','SKT'),
                    (110,11,NULL,'legacy','UNKNOWN',NULL,'both','KT'),
                    (120,12,true,'inactive','UNKNOWN',NULL,'offline','SKT'),
                    (140,14,false,'hidden','UNKNOWN',NULL,'offline','SKT'),
                    (150,15,true,'zero','UNKNOWN',NULL,'online','LGU'),
                    (200,20,true,'other','UNKNOWN',NULL,'offline','SKT'),
                    (300,30,true,'invalid','UNKNOWN',NULL,'offline','SKT');
                INSERT INTO carrierTierBenefit VALUES
                    (1000,100,'VIP','온라인: 쿠폰 / 오프라인: 매장'),(1001,100,'BASIC','원본 context'),
                    (1100,110,'CUSTOM_GRADE','legacy context'),(1200,120,'VIP','inactive'),
                    (1400,140,'VIP','hidden'),(2000,200,'VIP','other');
                """);
        try (var input = getClass().getResourceAsStream("/db/migration/V20260911_0002__store_map_read_normalization.sql")) {
            jdbc.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        try (var input = getClass().getResourceAsStream("/db/migration/V20261112_0001__create_partner_benefit_payload.sql")) {
            jdbc.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        var redisFactory = mock(org.springframework.data.redis.connection.RedisConnectionFactory.class);
        var redisConnection = mock(org.springframework.data.redis.connection.RedisConnection.class);
        redisStrings = mock(org.springframework.data.redis.connection.RedisStringCommands.class);
        when(redisFactory.getConnection()).thenReturn(redisConnection);
        when(redisConnection.stringCommands()).thenReturn(redisStrings);
        cacheManager = (org.springframework.data.redis.cache.RedisCacheManager) new com.itplace.userapi.common.redis.CacheConfig()
                .cacheManager(redisFactory,
                        org.springframework.data.redis.cache.CacheStatisticsCollector.create());
        cacheManager.afterPropertiesSet();
        partners = mock(com.itplace.userapi.partner.repository.PartnerRepository.class);
        benefitSource = mock(PartnerBenefitCacheService.class);
        snapshots = new PartnerBenefitSnapshotStore(named, cacheManager, partners, benefitSource);
        counted.reset();
    }

    @AfterEach
    void close() { if (pool != null) pool.close(); }

    @Test
    void preservesNumericOrderingAndLimitBeforeFetchingDistinctPartnerBenefitsInOneStatement() {
        List<Long> expected = named.query(StorePreviewSql.IN_VIEW, params(3), (row, index) -> row.getLong(1));
        assertThat(expected).containsExactly(2L, 3L, 1L);
        counted.reset();

        var rows = read(null, 3);

        assertThat(rows.stores()).extracting(row -> row[0]).containsExactlyElementsOf(expected);
        assertThat(rows.stores().get(0)[7]).isEqualTo(37.502); // geometry differs from the numeric sort key
        assertThat(rows.benefits()).hasSize(7); // 3 stores + 7 benefit rows, not a store/benefit cross product
        assertThat(rows.benefits()).extracting(row -> row.getBenefitId())
                .containsExactlyInAnyOrder(10L, 10L, 11L, 13L, 14L, 15L, 20L);
        assertSingleReadTransaction();

        counted.reset();
        var limited = read(null, 1);
        assertThat(limited.stores()).extracting(row -> row[0]).containsExactly(2L);
        assertThat(limited.benefits()).allSatisfy(row -> assertThat(row.getPartnerId()).isEqualTo(1L));
        assertSingleReadTransaction();
    }

    @Test
    void usesExistingConvertersAndAssemblerForNullActiveNoPolicyAndZeroTierRows() {
        var rows = read(null, 3);
        var first = rows.benefits().stream().filter(row -> Long.valueOf(1000).equals(row.getTierId())).findFirst().orElseThrow();
        assertThat(first.getMainCategory()).isEqualTo(MainCategory.BASIC_BENEFIT);
        assertThat(first.getUsageType()).isEqualTo(UsageType.OFFLINE);
        assertThat(first.getGrade()).isEqualTo(Grade.VIP);
        assertThat(first.getContext()).isEqualTo("온라인: 쿠폰 / 오프라인: 매장");
        assertThat(benefit(rows, 11).getGrade()).isEqualTo(Grade.of("CUSTOM_GRADE"));
        assertThat(benefit(rows, 11).getBenefitActive()).isNull();
        assertThat(benefit(rows, 11).getPolicyActive()).isNull();
        assertThat(benefit(rows, 13).getPolicyId()).isNull();
        assertThat(benefit(rows, 14).getPolicyId()).isNull();
        assertThat(benefit(rows, 15).getTierId()).isNull();
        PartnerBenefitCacheService assembler = new PartnerBenefitCacheService(
                null, null, null, null, null, null, null, null);
        var benefits = assembler.assembleDirectRows(List.of(1L, 2L), rows.benefits());
        assertThat(benefits.get(1L)).hasSize(5);
        assertThat(benefits.get(1L).stream().filter(dto -> dto.getBenefitId() == 10L).findFirst().orElseThrow().getTierBenefits()).hasSize(2);
        assertThat(benefits.get(1L).stream().filter(dto -> dto.getBenefitId() == 13L).findFirst().orElseThrow().getTierBenefits()).isEmpty();
        assertThat(benefits.get(2L)).hasSize(1);
        assertSingleReadTransaction();
    }

    @Test
    void emptyAndCategoryResultsDoNotFetchUnselectedPartners() {
        assertThat(read("없는 분류", 3).stores()).isEmpty();
        assertSingleReadTransaction();
        counted.reset();
        var category = read("보관", 3);
        assertThat(category.stores()).isEmpty(); // business/name rule still runs before LIMIT
        assertThat(category.benefits()).isEmpty();
        assertSingleReadTransaction();
    }

    @Test
    void snapshotFetchIsOneStatementWithDistinctPayloadsAndDecodesAfterConnectionRelease() {
        var values = snapshotValues();
        new TransactionTemplate(transactions).executeWithoutResult(status -> snapshots.replace(List.of(1L, 2L, 3L), values));
        counted.reset();
        var proxy = transactional(repository);
        var service = new StorePreviewQueryService(null, null, null, proxy, snapshots);
        var lookup = service.findStorePreviewsInViewWithSnapshots(37.49, 37.51, 126.99, 127.01, 37.5, 127, null, 3);
        assertThat(lookup.previews()).extracting(p -> p.getStoreId()).containsExactly(2L, 3L, 1L);
        assertThat(lookup.benefitsByPartner()).containsOnlyKeys(1L, 2L);
        assertThat(lookup.benefitsByPartner()).usingRecursiveComparison().isEqualTo(
                java.util.Map.of(1L, values.get(1L), 2L, values.get(2L)));
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        assertSingleReadTransaction();
        counted.reset();
        var raw = transaction.execute(status -> repository.findInViewWithSnapshots(37.49, 37.51, 126.99, 127.01,
                37.5, 127, null, 3));
        assertThat(raw.payloads()).hasSize(2); // repeated partner stores never repeat JSON payloads
        assertSingleReadTransaction();
    }

    @Test
    void snapshotMissingAndInvalidRowsFailRatherThanPretendingToHaveEmptyBenefits() {
        var values = snapshotValues();
        new TransactionTemplate(transactions).executeWithoutResult(status -> snapshots.replace(List.of(1L, 2L, 3L), values));
        named.getJdbcTemplate().update("DELETE FROM partner_benefit_payload WHERE partner_id=2");
        var rows = transaction.execute(status -> repository.findInViewWithSnapshots(37.49, 37.51, 126.99, 127.01,
                37.5, 127, null, 3));
        assertThatThrownBy(() -> snapshots.decode(rows.payloads())).hasMessageContaining("missing partner benefit snapshot: 2");
        assertThatThrownBy(() -> snapshots.decode(java.util.Map.of(1L, "invalid-json")))
                .hasMessageContaining("invalid partner benefit snapshot: 1");
        assertThatThrownBy(() -> snapshots.decode(java.util.Map.of(1L, "null")))
                .hasMessageContaining("invalid partner benefit snapshot: 1");
    }

    @Test
    void rebuildIsAtomicUsesRedisSourceIncludesEmptyPartnersAndExplicitlyRefreshesChanges() {
        var ids = List.of(1L, 2L, 3L);
        when(partners.findAll()).thenReturn(ids.stream().map(id ->
                com.itplace.userapi.partner.entity.Partner.builder().partnerId(id).build()).toList());
        var values = snapshotValues();
        when(benefitSource.loadSnapshotSource(ids)).thenReturn(values);
        var store = transactional(snapshots);
        var first = store.rebuild();
        assertThat(first.rows()).isEqualTo(3);
        assertThat(first.bytes()).isPositive();
        assertThat(first.checksum()).hasSize(64);
        assertThat(store.rebuild()).isEqualTo(first);
        String emptyPayload = named.getJdbcTemplate().queryForObject(
                "SELECT payload FROM partner_benefit_payload WHERE partner_id=2", String.class);
        assertThat(snapshots.decode(java.util.Map.of(2L, emptyPayload)).get(2L)).isEmpty();
        var serializer = cacheManager.getCacheConfigurations().get("partner-benefits-v3").getValueSerializationPair();
        assertThat(java.nio.ByteBuffer.wrap(emptyPayload.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(serializer.write(values.get(2L)));

        // A failure after writing partner 1 must not publish a partial new snapshot.
        var changed = snapshotValues();
        changed.get(1L).get(0).getTierBenefits().clear();
        when(benefitSource.loadSnapshotSource(ids)).thenReturn(java.util.Map.of(1L, changed.get(1L)));
        assertThatThrownBy(store::rebuild).hasMessageContaining("omitted partner 2");
        assertThat(storePayload(1L)).isEqualTo(serialized(values.get(1L)));
        when(benefitSource.loadSnapshotSource(ids)).thenReturn(changed);
        assertThat(store.rebuild().checksum()).isNotEqualTo(first.checksum());
        assertThat(storePayload(1L)).isEqualTo(serialized(changed.get(1L)));
    }

    @Test
    void prewarmWritesIdenticalCommittedPayloadsWithExistingKeysAndSevenDayTtlAndRejectsMissingRows() {
        var ids = List.of(1L, 2L, 3L);
        new TransactionTemplate(transactions).executeWithoutResult(status -> snapshots.replace(ids, snapshotValues()));
        assertThat(transactional(snapshots).prewarmRedis()).isEqualTo(3);
        var keys = org.mockito.ArgumentCaptor.forClass(byte[].class);
        var payloads = org.mockito.ArgumentCaptor.forClass(byte[].class);
        var expirations = org.mockito.ArgumentCaptor.forClass(org.springframework.data.redis.core.types.Expiration.class);
        org.mockito.Mockito.verify(redisStrings, org.mockito.Mockito.times(3)).set(keys.capture(), payloads.capture(),
                expirations.capture(), org.mockito.ArgumentMatchers.any());
        for (int index = 0; index < ids.size(); index++) {
            assertThat(new String(keys.getAllValues().get(index), StandardCharsets.UTF_8))
                    .isEqualTo("partner-benefits-v3::" + ids.get(index));
            assertThat(new String(payloads.getAllValues().get(index), StandardCharsets.UTF_8))
                    .isEqualTo(storePayload(ids.get(index)));
            assertThat(expirations.getAllValues().get(index).getExpirationTimeInMilliseconds())
                    .isEqualTo(java.time.Duration.ofDays(7).toMillis());
        }
        named.getJdbcTemplate().update("DELETE FROM partner_benefit_payload WHERE partner_id=2");
        org.mockito.Mockito.clearInvocations(redisStrings);
        assertThatThrownBy(() -> transactional(snapshots).prewarmRedis()).hasMessageContaining("missing partner benefit snapshot: 2");
        org.mockito.Mockito.verifyNoInteractions(redisStrings);
    }

    private java.util.Map<Long, List<com.itplace.userapi.map.dto.BenefitCacheDto>> snapshotValues() {
        var tiers = new java.util.ArrayList<>(List.of(
                com.itplace.userapi.map.dto.response.TierBenefitDto.builder().benefitId(10L)
                        .carrier(com.itplace.userapi.benefit.entity.enums.Carrier.LGU).grade(Grade.VIP).context("first").build(),
                com.itplace.userapi.map.dto.response.TierBenefitDto.builder().benefitId(10L)
                        .carrier(com.itplace.userapi.benefit.entity.enums.Carrier.SKT).grade(Grade.BASIC).context("second").build()));
        return java.util.Map.of(1L, new java.util.ArrayList<>(List.of(new com.itplace.userapi.map.dto.BenefitCacheDto(
                10L, "혜택", UsageType.OFFLINE, MainCategory.BASIC_BENEFIT, tiers))),
                2L, new java.util.ArrayList<>(), 3L, new java.util.ArrayList<>());
    }

    private String storePayload(long id) {
        return named.getJdbcTemplate().queryForObject("SELECT payload FROM partner_benefit_payload WHERE partner_id=?", String.class, id);
    }

    private String serialized(Object value) {
        var buffer = cacheManager.getCacheConfigurations().get("partner-benefits-v3").getValueSerializationPair().write(value);
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private <T> T transactional(T target) {
        var factory = new org.springframework.aop.framework.ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new org.springframework.transaction.interceptor.TransactionInterceptor(transactions,
                new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }

    private com.itplace.userapi.benefit.repository.PartnerBenefitDirectRow benefit(
            StorePreviewSingleQueryRepository.RawLookup rows, long id) {
        return rows.benefits().stream().filter(row -> row.getBenefitId() == id).findFirst().orElseThrow();
    }

    private StorePreviewSingleQueryRepository.RawLookup read(String category, int limit) {
        return transaction.execute(status -> repository.findInView(37.49, 37.51, 126.99, 127.01,
                37.5, 127, category, limit));
    }

    private MapSqlParameterSource params(int limit) {
        return new MapSqlParameterSource().addValue("minLat", 37.49).addValue("maxLat", 37.51)
                .addValue("minLng", 126.99).addValue("maxLng", 127.01)
                .addValue("centerLat", 37.5).addValue("centerLng", 127)
                .addValue("category", null, Types.VARCHAR).addValue("limit", limit);
    }

    private void assertSingleReadTransaction() {
        assertThat(counted.statements).isEqualTo(1);
        assertThat(counted.begins).isEqualTo(1);
        assertThat(counted.commits).isEqualTo(1);
        assertThat(counted.readOnlyAtStatement).isTrue();
    }

    private static final class CountingDataSource extends DelegatingDataSource {
        int statements;
        int begins;
        int commits;
        boolean readOnlyAtStatement;
        CountingDataSource(DataSource source) { super(source); }
        void reset() { statements = begins = commits = 0; readOnlyAtStatement = false; }
        @Override public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("prepareStatement")) {
                            statements++;
                            readOnlyAtStatement = connection.isReadOnly();
                        }
                        if (method.getName().equals("setAutoCommit") && Boolean.FALSE.equals(args[0])) begins++;
                        if (method.getName().equals("commit")) commits++;
                        try { return method.invoke(connection, args); }
                        catch (InvocationTargetException failure) { throw failure.getCause(); }
                    });
        }
    }
}
