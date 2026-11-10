package com.itplace.userapi.map.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.itplace.userapi.map.dto.BenefitCacheDto;
import com.itplace.userapi.map.repository.StoreRepository;
import com.itplace.userapi.map.repository.StorePreviewSingleQueryRepository;
import com.itplace.userapi.map.repository.projection.StorePreviewProjection;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class StorePreviewQueryServiceTest {

    @Mock
    private StoreRepository storeRepository;

    @Mock
    private EntityManager entityManager;

    @Mock
    private PartnerBenefitCacheService partnerBenefitCacheService;

    @Mock
    private StorePreviewSingleQueryRepository singleQueryRepository;

    @InjectMocks
    private StorePreviewQueryService queryService;

    @Test
    void findStorePreviewsInViewReturnsDetachedSnapshot() {
        Object[] row = {1L,10L,"GS25 강남점","편의점","GS25","생활/편의",null,
                37.501,127.001,null,null,null,null,true};
        when(storeRepository.findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300
        )).thenReturn(List.<Object[]>of(row));

        List<StorePreviewProjection> result = queryService.findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300
        );

        row[2] = "변경된 JDBC row";
        assertThat(result).singleElement()
                .satisfies(snapshot -> {
                    assertThat(snapshot.getStoreId()).isEqualTo(1L);
                    assertThat(snapshot.getPartnerId()).isEqualTo(10L);
                    assertThat(snapshot.getStoreName()).isEqualTo("GS25 강남점");
                    assertThat(snapshot.getBusiness()).isEqualTo("편의점");
                    assertThat(snapshot.getPartnerName()).isEqualTo("GS25");
                    assertThat(snapshot.getCategory()).isEqualTo("생활/편의");
                    assertThat(snapshot.getLatitude()).isEqualTo(37.501);
                    assertThat(snapshot.getLongitude()).isEqualTo(127.001);
                    assertThat(snapshot.getHasCoupon()).isTrue();
                });
        verify(storeRepository).findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300
        );
    }

    @Test
    void singleQueryMapsDetachedStoresAndReusesOnlyPureAssembler() {
        Object[] store = previewRow(1L, 10L, "GS25 매장");
        var rows = new StorePreviewSingleQueryRepository.RawLookup(List.<Object[]>of(store), List.of());
        when(singleQueryRepository.findInView(1, 2, 3, 4, 1.5, 3.5, null, 50)).thenReturn(rows);
        when(partnerBenefitCacheService.assembleDirectRows(List.of(10L), List.of()))
                .thenReturn(Map.of(10L, List.of()));

        var result = queryService.findStorePreviewsInViewSingleQuery(1, 2, 3, 4, 1.5, 3.5, null, 50);

        store[2] = "changed";
        assertThat(result.previews()).singleElement().satisfies(row ->
                assertThat(row.getStoreName()).isEqualTo("GS25 매장"));
        assertThat(result.benefitsByPartner()).containsOnlyKeys(10L);
        verify(partnerBenefitCacheService).assembleDirectRows(List.of(10L), List.of());
        org.mockito.Mockito.verifyNoMoreInteractions(partnerBenefitCacheService);
        org.mockito.Mockito.verifyNoInteractions(storeRepository, entityManager);
    }

    @Test
    void joinedViewportQueryLoadsBenefitsForDistinctSelectedPartnersInsideQueryBoundary() {
        Object[] first = previewRow(1L, 10L, "GS25 첫 매장");
        Object[] second = previewRow(2L, 10L, "GS25 둘째 매장");
        when(storeRepository.findStorePreviewsInView(1, 2, 3, 4, 1.5, 3.5, null, 50))
                .thenReturn(List.<Object[]>of(first, second));
        when(partnerBenefitCacheService.getBenefitsBatchInCurrentReadOnlyTransaction(List.of(10L)))
                .thenReturn(Map.of(10L, List.of(new BenefitCacheDto(100L, "혜택", List.of()))));

        StorePreviewQueryService.StorePreviewLookup lookup = queryService.findStorePreviewsInViewWithBenefits(
                1, 2, 3, 4, 1.5, 3.5, null, 50);

        assertThat(lookup.previews()).extracting(StorePreviewProjection::getStoreId).containsExactly(1L, 2L);
        assertThat(lookup.benefitsByPartner()).containsOnlyKeys(10L);
        verify(partnerBenefitCacheService).getBenefitsBatchInCurrentReadOnlyTransaction(List.of(10L));
    }

    @Test
    void joinedViewportPageKeepsSentinelRowButExcludesItFromBenefitBatch() {
        when(storeRepository.findStorePreviewPageInView(1, 2, 3, 4, null, 40L, 2))
                .thenReturn(List.<Object[]>of(previewRow(41L, 10L, "visible"), previewRow(42L, 20L, "sentinel")));
        when(partnerBenefitCacheService.getBenefitsBatchInCurrentReadOnlyTransaction(List.of(10L)))
                .thenReturn(Map.of());

        StorePreviewQueryService.StorePreviewLookup lookup = queryService.findStorePreviewPageInViewWithBenefits(
                1, 2, 3, 4, null, 40L, 1);

        assertThat(lookup.previews()).extracting(StorePreviewProjection::getStoreId).containsExactly(41L, 42L);
        verify(storeRepository).findStorePreviewPageInView(1, 2, 3, 4, null, 40L, 2);
        verify(partnerBenefitCacheService).getBenefitsBatchInCurrentReadOnlyTransaction(List.of(10L));
    }

    @Test
    void joinedNearbyPageExcludesSentinelPartnerFromBenefitBatch() {
        when(storeRepository.findNearbyStorePreviewPage("식당", 37.5, 127.0, 1000, 40L, 2))
                .thenReturn(List.<Object[]>of(previewRow(41L, 10L, "visible"), previewRow(42L, 20L, "sentinel")));
        when(partnerBenefitCacheService.getBenefitsBatchInCurrentReadOnlyTransaction(List.of(10L)))
                .thenReturn(Map.of());

        StorePreviewQueryService.StorePreviewLookup lookup = queryService.findNearbyStorePreviewPageWithBenefits(
                "식당", 37.5, 127.0, 1000, 40L, 1);

        assertThat(lookup.previews()).extracting(StorePreviewProjection::getStoreId).containsExactly(41L, 42L);
        verify(partnerBenefitCacheService).getBenefitsBatchInCurrentReadOnlyTransaction(List.of(10L));
    }

    @Test
    void joinedTransactionMethodsRequireSameReadOnlyTransaction() throws Exception {
        assertReadOnlyTransaction("findStorePreviewsInViewSingleQuery",
                double.class, double.class, double.class, double.class, double.class, double.class, String.class, int.class);
        assertReadOnlyTransaction("findStorePreviewsInViewWithBenefits",
                double.class, double.class, double.class, double.class, double.class, double.class, String.class, int.class);
        assertReadOnlyTransaction("findStorePreviewPageInViewWithBenefits",
                double.class, double.class, double.class, double.class, String.class, long.class, int.class);
        assertReadOnlyTransaction("findNearbyStorePreviewPageWithBenefits",
                String.class, double.class, double.class, double.class, long.class, int.class);
        Transactional access = PartnerBenefitCacheService.class.getMethod(
                "getBenefitsBatchInCurrentReadOnlyTransaction", List.class).getAnnotation(Transactional.class);
        assertThat(access.propagation()).isEqualTo(Propagation.MANDATORY);
        assertThat(access.readOnly()).isTrue();
    }

    private void assertReadOnlyTransaction(String method, Class<?>... params) throws Exception {
        Transactional transaction = StorePreviewQueryService.class.getMethod(method, params)
                .getAnnotation(Transactional.class);
        assertThat(transaction.readOnly()).isTrue();
        assertThat(transaction.timeout()).isEqualTo(5);
        assertThat(transaction.propagation()).isEqualTo(Propagation.REQUIRED);
    }

    private static Object[] previewRow(Long storeId, Long partnerId, String name) {
        return new Object[]{storeId, partnerId, name, "편의점", "GS25", "생활/편의", null,
                37.501, 127.001, null, null, null, null, true};
    }

    @Test
    void previewOrchestrationRunsOutsideTransactionAndDatabaseQueryUsesReadOnlyTransaction() throws Exception {
        Method orchestrationMethod = StoreServiceImpl.class.getMethod(
                "findStoresInViewPreviews",
                double.class,
                double.class,
                double.class,
                double.class,
                String.class,
                double.class,
                double.class,
                int.class,
                boolean.class
        );
        Method queryMethod = StorePreviewQueryService.class.getMethod(
                "findStorePreviewsInView",
                double.class,
                double.class,
                double.class,
                double.class,
                double.class,
                double.class,
                String.class,
                int.class
        );

        Transactional orchestrationTransaction = orchestrationMethod.getAnnotation(Transactional.class);
        Transactional queryTransaction = queryMethod.getAnnotation(Transactional.class);

        assertThat(orchestrationTransaction.propagation()).isEqualTo(Propagation.NOT_SUPPORTED);
        assertThat(queryTransaction.readOnly()).isTrue();
        assertThat(queryTransaction.timeout()).isEqualTo(5);
        assertThat(queryTransaction.propagation()).isEqualTo(Propagation.REQUIRED);

        Transactional keywordTransaction = StorePreviewQueryService.class.getMethod(
                "searchEligibleNearbyStoreIds", double.class, double.class, String.class, String.class
        ).getAnnotation(Transactional.class);
        assertThat(keywordTransaction.readOnly()).isTrue();
        assertThat(keywordTransaction.timeout()).isEqualTo(5);
        assertThat(keywordTransaction.propagation()).isEqualTo(Propagation.REQUIRED);

        Method batchMethod = StoreServiceImpl.class.getMethod(
                "findStoresInViewPreviewBatch",
                double.class,
                double.class,
                double.class,
                double.class,
                String.class,
                int.class
        );
        Transactional batchTransaction = batchMethod.getAnnotation(Transactional.class);
        assertThat(batchTransaction.propagation()).isEqualTo(Propagation.NOT_SUPPORTED);
    }
}
