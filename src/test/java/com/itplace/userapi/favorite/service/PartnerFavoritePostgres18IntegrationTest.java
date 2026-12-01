package com.itplace.userapi.favorite.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.itplace.userapi.benefit.entity.Benefit;
import com.itplace.userapi.benefit.entity.BenefitCarrierPolicy;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.PublicationStatus;
import com.itplace.userapi.benefit.repository.BenefitCarrierPolicyRepository;
import com.itplace.userapi.benefit.repository.BenefitRepository;
import com.itplace.userapi.benefit.service.BenefitPreviewSummaryBuilder;
import com.itplace.userapi.favorite.entity.Favorite;
import com.itplace.userapi.favorite.repository.FavoriteRepository;
import com.itplace.userapi.log.service.LogService;
import com.itplace.userapi.partner.entity.Partner;
import com.itplace.userapi.partner.repository.PartnerRepository;
import com.itplace.userapi.reference.ReferenceDataService;
import com.itplace.userapi.user.entity.Role;
import com.itplace.userapi.user.entity.User;
import com.itplace.userapi.user.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

class PartnerFavoritePostgres18IntegrationTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18-alpine");
    private static LocalContainerEntityManagerFactoryBean factory;
    private static JpaTransactionManager txManager;

    private UserRepository users;
    private BenefitRepository benefits;
    private BenefitCarrierPolicyRepository policies;
    private FavoriteRepository favorites;
    private PartnerRepository partners;
    private FavoriteServiceImpl service;

    @BeforeAll
    static void startJpa() {
        POSTGRES.start();
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setPackagesToScan("com.itplace.userapi.benefit.entity", "com.itplace.userapi.partner.entity",
                "com.itplace.userapi.favorite.entity", "com.itplace.userapi.user.entity");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect"));
        factory.afterPropertiesSet();
        txManager = new JpaTransactionManager(factory.getObject());
    }

    @AfterAll
    static void stopJpa() {
        if (factory != null) factory.destroy();
        if (POSTGRES.isRunning()) POSTGRES.stop();
    }

    @BeforeEach
    void setupRepositoriesAndService() {
        var repositoryFactory = repositoryFactory();
        users = repositoryFactory.getRepository(UserRepository.class);
        benefits = repositoryFactory.getRepository(BenefitRepository.class);
        policies = repositoryFactory.getRepository(BenefitCarrierPolicyRepository.class);
        favorites = repositoryFactory.getRepository(FavoriteRepository.class);
        partners = repositoryFactory.getRepository(PartnerRepository.class);
        service = new FavoriteServiceImpl(mock(ReferenceDataService.class), favorites, users, benefits,
                policies, repositoryFactory.getRepository(com.itplace.userapi.benefit.repository.CarrierTierBenefitRepository.class),
                mock(BenefitPreviewSummaryBuilder.class), mock(LogService.class));
        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            favorites.deleteAll();
            policies.deleteAll();
            benefits.deleteAll();
            partners.deleteAll();
            users.deleteAll();
        });
    }

    @Test
    void legacyVariantsGroupBeforePagingFilterByPartnerAndRemoveOnlyOneUsersRows() {
        User first = user("first@itplace.test");
        User second = user("second@itplace.test");
        Partner cafe = partner("Cafe Brand", "푸드");
        Partner shop = partner("Shop Brand", "쇼핑");
        Partner retired = partner("Retired Brand", "푸드");
        Benefit cafeActive = benefit(cafe, true, true, PublicationStatus.APPROVED);
        Benefit cafeSecond = benefit(cafe, true, true, PublicationStatus.APPROVED, Carrier.KT);
        Benefit cafeHidden = benefit(cafe, false, true, PublicationStatus.HELD);
        Benefit shopActive = benefit(shop, true, true, PublicationStatus.APPROVED);
        Benefit retiredHidden = benefit(retired, false, true, PublicationStatus.HELD);
        new TransactionTemplate(txManager).executeWithoutResult(status -> favorites.saveAllAndFlush(List.of(
                favorite(first, cafeActive), favorite(first, cafeSecond), favorite(first, cafeHidden),
                favorite(first, shopActive), favorite(first, retiredHidden), favorite(second, cafeActive))));

        var all = new TransactionTemplate(txManager).execute(status -> service.getPartnerFavorites(
                first.getId(), null, null, org.springframework.data.domain.PageRequest.of(0, 1)));
        assertThat(all.getTotalElements()).isEqualTo(3);
        assertThat(all.getTotalPages()).isEqualTo(3);
        assertThat(all.getContent()).hasSize(1);
        var beyondEnd = new TransactionTemplate(txManager).execute(status -> service.getPartnerFavorites(
                first.getId(), null, null, org.springframework.data.domain.PageRequest.of(10, 1)));
        assertThat(beyondEnd.getContent()).isEmpty();
        assertThat(beyondEnd.getTotalElements()).isEqualTo(3);
        var food = new TransactionTemplate(txManager).execute(status -> service.getPartnerFavorites(
                first.getId(), "푸드", "Cafe", org.springframework.data.domain.PageRequest.of(0, 10)));
        assertThat(food.getTotalElements()).isEqualTo(1);
        assertThat(food.getContent()).singleElement().satisfies(item -> {
            assertThat(item.getPartnerId()).isEqualTo(cafe.getPartnerId());
            assertThat(item.getPartnerName()).isEqualTo("Cafe Brand");
            assertThat(item.getBenefitName()).isEqualTo("Cafe Brand");
            assertThat(item.getBenefitId()).isEqualTo(cafeActive.getBenefitId());
            assertThat(item.getCarriers()).containsExactly(Carrier.SKT, Carrier.KT);
            assertThat(item.getPreviews()).isEmpty();
        });
        var retiredPage = new TransactionTemplate(txManager).execute(status -> service.getPartnerFavorites(
                first.getId(), "푸드", "Retired", org.springframework.data.domain.PageRequest.of(0, 10)));
        assertThat(retiredPage.getContent()).singleElement().satisfies(item -> {
            assertThat(item.getPartnerId()).isEqualTo(retired.getPartnerId());
            assertThat(item.getBenefitId()).isEqualTo(retiredHidden.getBenefitId());
            assertThat(item.getCarriers()).isEmpty();
        });
        List<Long> savedIds = new TransactionTemplate(txManager).execute(status -> service.getPartnerFavoriteStates(
                first.getId(), List.of(cafe.getPartnerId(), shop.getPartnerId(), 999L)));
        assertThat(savedIds)
                .containsExactlyInAnyOrder(cafe.getPartnerId(), shop.getPartnerId());

        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            service.addPartnerFavorite(first.getId(), cafe.getPartnerId());
            service.removePartnerFavorite(first.getId(), cafe.getPartnerId());
            service.removePartnerFavorite(first.getId(), cafe.getPartnerId());
        });
        assertThat(favorites.findByUserAndPartner(first.getId(), cafe.getPartnerId())).isEmpty();
        assertThat(favorites.findByUserAndPartner(second.getId(), cafe.getPartnerId())).hasSize(1);
    }

    @Test
    void repeatedPartnerWritesAndConcurrentOperationsSerializeOnUserRow() throws Exception {
        User user = user("race@itplace.test");
        Partner partner = partner("Race Brand", "푸드");
        benefit(partner, true, true, PublicationStatus.APPROVED);
        runConcurrent(user.getId(), partner.getPartnerId(), false, 8);
        assertThat(favorites.findByUserAndPartner(user.getId(), partner.getPartnerId())).hasSize(1);
        runConcurrent(user.getId(), partner.getPartnerId(), true, 8);
        assertThat(favorites.findByUserAndPartner(user.getId(), partner.getPartnerId())).isEmpty();
        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            service.addPartnerFavorite(user.getId(), partner.getPartnerId());
            service.addPartnerFavorite(user.getId(), partner.getPartnerId());
        });
        assertThat(favorites.findByUserAndPartner(user.getId(), partner.getPartnerId())).hasSize(1);
    }

    private void runConcurrent(Long userId, Long partnerId, boolean delete, int count) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        try {
            List<? extends Future<?>> futures = java.util.stream.IntStream.range(0, count).mapToObj(index -> executor.submit(() -> {
                var em = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
                var repositories = new JpaRepositoryFactory(em);
                var localService = new FavoriteServiceImpl(mock(ReferenceDataService.class),
                        repositories.getRepository(FavoriteRepository.class), repositories.getRepository(UserRepository.class),
                        repositories.getRepository(BenefitRepository.class),
                        repositories.getRepository(BenefitCarrierPolicyRepository.class),
                        repositories.getRepository(com.itplace.userapi.benefit.repository.CarrierTierBenefitRepository.class),
                        mock(BenefitPreviewSummaryBuilder.class), mock(LogService.class));
                try {
                    new TransactionTemplate(new JpaTransactionManager(factory.getObject())).executeWithoutResult(status -> {
                        if (delete) localService.removePartnerFavorite(userId, partnerId);
                        else localService.addPartnerFavorite(userId, partnerId);
                    });
                } finally {
                }
            })).toList();
            for (Future<?> future : futures) future.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private User user(String email) {
        return new TransactionTemplate(txManager).execute(status -> users.saveAndFlush(
                User.builder().email(email).role(Role.USER).build()));
    }

    private JpaRepositoryFactory repositoryFactory() {
        return new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory.getObject()));
    }

    private Partner partner(String name, String category) {
        return new TransactionTemplate(txManager).execute(status -> partners.saveAndFlush(
                Partner.builder().partnerName(name).category(category).build()));
    }

    private Benefit benefit(Partner partner, boolean active, boolean policyActive, PublicationStatus publication) {
        return benefit(partner, active, policyActive, publication, Carrier.SKT);
    }

    private Benefit benefit(Partner partner, boolean active, boolean policyActive, PublicationStatus publication,
                            Carrier carrier) {
        return new TransactionTemplate(txManager).execute(status -> {
            Benefit benefit = benefits.saveAndFlush(Benefit.builder()
                    .partner(partners.getReferenceById(partner.getPartnerId()))
                    .benefitName("Benefit " + System.nanoTime()).active(active).build());
            policies.saveAndFlush(BenefitCarrierPolicy.builder().benefit(benefit).carrier(carrier)
                    .active(policyActive).publicationStatus(publication).build());
            return benefit;
        });
    }

    private Favorite favorite(User user, Benefit benefit) {
        return Favorite.builder().user(users.getReferenceById(user.getId()))
                .benefit(benefits.getReferenceById(benefit.getBenefitId())).build();
    }
}
