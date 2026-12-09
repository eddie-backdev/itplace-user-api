package com.itplace.userapi.map.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.itplace.userapi.benefit.repository.BenefitCarrierPolicyRepository;
import com.itplace.userapi.benefit.repository.BenefitRepository;
import com.itplace.userapi.benefit.repository.CarrierTierBenefitRepository;
import com.itplace.userapi.benefit.repository.PartnerBenefitDirectRepository;
import com.itplace.userapi.benefit.repository.PartnerBenefitDirectRow;
import com.itplace.userapi.map.repository.StoreRepository;
import com.itplace.userapi.map.repository.StorePreviewSingleQueryRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.CacheStatisticsCollector;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Tests transaction ownership with PostgreSQL probes; repository calls are mocked, not business SQL. */
@Testcontainers(disabledWithoutDocker = true)
class StorePreviewJoinedReadTransactionTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgis/postgis:16-3.4-alpine")
                    .asCompatibleSubstituteFor("postgres"));

    private final StoreRepository stores = mock(StoreRepository.class);
    private final PartnerBenefitDirectRepository direct = mock(PartnerBenefitDirectRepository.class);
    private final BenefitRepository legacyBenefits = mock(BenefitRepository.class);
    private final BenefitCarrierPolicyRepository legacyPolicies = mock(BenefitCarrierPolicyRepository.class);
    private final CarrierTierBenefitRepository legacyTiers = mock(CarrierTierBenefitRepository.class);
    private final CacheManager cacheManager = mock(CacheManager.class);
    private final RedisConnectionFactory redis = mock(RedisConnectionFactory.class);
    private final CacheStatisticsCollector statistics = mock(CacheStatisticsCollector.class);
    private final List<List<?>> observations = new ArrayList<>();
    private HikariDataSource pool;
    private CountingDataSource dataSource;
    private LocalContainerEntityManagerFactoryBean factory;
    private EntityManager entityManager;
    private PartnerBenefitCacheService benefitTarget;
    private PartnerBenefitCacheService benefits;
    private StorePreviewQueryService service;
    private int storeAccesses;
    private int benefitAccesses;

    @BeforeEach
    void createTransactionProxies() {
        pool = new HikariDataSource();
        pool.setJdbcUrl(POSTGRES.getJdbcUrl());
        pool.setUsername(POSTGRES.getUsername());
        pool.setPassword(POSTGRES.getPassword());
        pool.setMaximumPoolSize(1);
        dataSource = new CountingDataSource(pool);
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setPackagesToScan("com.itplace.userapi.map.service");
        factory.afterPropertiesSet();
        entityManager = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
        JpaTransactionManager transactions = new JpaTransactionManager(factory.getObject());
        benefitTarget = spy(new PartnerBenefitCacheService(legacyBenefits, legacyPolicies, legacyTiers,
                cacheManager, redis, statistics, transactions, direct));
        benefits = transactionalProxy(benefitTarget, transactions);
        service = transactionalProxy(new StorePreviewQueryService(stores, entityManager, benefits, mock(StorePreviewSingleQueryRepository.class), mock(PartnerBenefitSnapshotStore.class)), transactions);
        dataSource.reset();
    }

    @AfterEach
    void closeJpa() {
        if (factory != null) factory.destroy();
        if (pool != null) pool.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"viewport", "viewportPage", "nearbyPage"})
    void storeAndBenefitsJoinOneReadOnlyPostgresTransaction(String route) {
        stubStores(route, List.of(storeRow(1, 7), storeRow(2, 7), storeRow(3, 8)));
        PartnerBenefitDirectRow row = mock(PartnerBenefitDirectRow.class);
        when(row.getBenefitId()).thenReturn(91L);
        when(row.getBenefitActive()).thenReturn(true);
        when(row.getPartnerId()).thenReturn(7L);
        when(row.getBenefitName()).thenReturn("Discount");
        when(direct.findRowsByPartnerIds(anyList())).thenAnswer(invocation -> {
            benefitAccesses++;
            observeCurrentTransaction();
            return List.of(row);
        });

        StorePreviewQueryService.StorePreviewLookup result = query(route);

        // Page rows retain the sentinel, but only the two visible stores supply benefit IDs.
        List<Long> expectedIds = route.equals("viewport") ? List.of(7L, 8L) : List.of(7L);
        assertThat(result.previews()).hasSize(3);
        assertThat(result.benefitsByPartner()).containsOnlyKeys(expectedIds);
        assertThat(result.benefitsByPartner().get(7L)).hasSize(1);
        verify(direct).findRowsByPartnerIds(expectedIds);
        assertThat(storeAccesses).isEqualTo(1);
        assertThat(benefitAccesses).isEqualTo(1);
        assertThat(observations).hasSize(2);
        // PID and transaction_timestamp must both match across the repository boundaries.
        assertThat(observations.get(1)).isEqualTo(observations.get(0));
        assertOneCommittedTransaction();
        assertNoLegacyOrRedisAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"viewport", "viewportPage", "nearbyPage"})
    void emptyStoreResultSkipsBenefitRepository(String route) {
        stubStores(route, List.of());

        StorePreviewQueryService.StorePreviewLookup result = query(route);

        assertThat(result.previews()).isEmpty();
        assertThat(result.benefitsByPartner()).isEmpty();
        assertThat(storeAccesses).isEqualTo(1);
        assertThat(observations).hasSize(1);
        verifyNoInteractions(direct);
        assertOneCommittedTransaction();
        assertNoLegacyOrRedisAccess();
    }

    @Test
    void mandatoryBenefitEntryRejectsCallsWithoutTransaction() {
        assertThatThrownBy(() -> benefits.getBenefitsBatchInCurrentReadOnlyTransaction(List.of(7L)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(dataSource.begins).isZero();
        assertThat(dataSource.commits).isZero();
        verifyNoInteractions(direct);
        assertNoLegacyOrRedisAccess();
    }

    private void stubStores(String route, List<Object[]> rows) {
        var answer = (org.mockito.stubbing.Answer<List<Object[]>>) invocation -> {
            storeAccesses++;
            observeCurrentTransaction();
            return rows;
        };
        switch (route) {
            case "viewport" -> when(stores.findStorePreviewsInView(37.0, 38.0, 126.0, 128.0,
                    37.5, 127.0, null, 3)).thenAnswer(answer);
            case "viewportPage" -> when(stores.findStorePreviewPageInView(37.0, 38.0, 126.0, 128.0,
                    null, 0L, 3)).thenAnswer(answer);
            case "nearbyPage" -> when(stores.findNearbyStorePreviewPage(null, 37.5, 127.0, 1000.0,
                    0L, 3)).thenAnswer(answer);
            default -> throw new IllegalArgumentException(route);
        }
    }

    private StorePreviewQueryService.StorePreviewLookup query(String route) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        return switch (route) {
            case "viewport" -> service.findStorePreviewsInViewWithBenefits(
                    37.0, 38.0, 126.0, 128.0, 37.5, 127.0, null, 3);
            case "viewportPage" -> service.findStorePreviewPageInViewWithBenefits(
                    37.0, 38.0, 126.0, 128.0, null, 0L, 2);
            case "nearbyPage" -> service.findNearbyStorePreviewPageWithBenefits(
                    null, 37.5, 127.0, 1000.0, 0L, 2);
            default -> throw new IllegalArgumentException(route);
        };
    }

    private void observeCurrentTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
        // One diagnostic SQL probe per repository call; these are not counted as business queries.
        Object[] values = (Object[]) entityManager.createNativeQuery(
                "SELECT pg_backend_pid(), current_setting('transaction_read_only'), transaction_timestamp()::text")
                .getSingleResult();
        assertThat(values[1]).isEqualTo("on");
        observations.add(List.of(values));
    }

    private void assertOneCommittedTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(dataSource.begins).isEqualTo(1);
        assertThat(dataSource.commits).isEqualTo(1);
        assertThat(dataSource.rollbacks).isZero();
    }

    private void assertNoLegacyOrRedisAccess() {
        verify(benefitTarget, never()).getBenefitsBatch(anyList());
        verifyNoInteractions(legacyBenefits, legacyPolicies, legacyTiers, cacheManager, redis, statistics);
    }

    @SuppressWarnings("unchecked")
    private static <T> T transactionalProxy(T target, JpaTransactionManager transactions) {
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(transactions);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(interceptor);
        return (T) proxy.getProxy();
    }

    private static Object[] storeRow(long storeId, long partnerId) {
        return new Object[] {storeId, partnerId, "Store", "Business", "Partner", "Cafe", null,
                37.5, 127.0, "Address", null, null, null, false};
    }

    /** Counts JDBC transaction boundaries independently of Spring's transaction metadata. */
    private static final class CountingDataSource extends DelegatingDataSource {
        private int begins;
        private int commits;
        private int rollbacks;

        private CountingDataSource(DataSource target) { super(target); }

        private void reset() { begins = commits = rollbacks = 0; }

        @Override
        public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                        if (method.getName().equals("setAutoCommit") && Boolean.FALSE.equals(args[0])) begins++;
                        if (method.getName().equals("commit")) commits++;
                        if (method.getName().equals("rollback")) rollbacks++;
                        try {
                            return method.invoke(connection, args);
                        } catch (InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                    });
        }
    }
}
