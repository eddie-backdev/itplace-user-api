package com.itplace.userapi.map.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.itplace.userapi.map.dto.BenefitCacheDto;
import com.itplace.userapi.map.dto.response.MapStoreClusterResponse;
import com.itplace.userapi.map.dto.response.MapStorePreviewBatchResponse;
import com.itplace.userapi.map.dto.response.MapStorePreviewResponse;
import com.itplace.userapi.map.dto.response.StoreDetailResponse;
import com.itplace.userapi.map.dto.response.TierBenefitDto;
import com.itplace.userapi.map.entity.Store;
import com.itplace.userapi.map.repository.StoreRepository;
import com.itplace.userapi.map.repository.projection.StorePreviewProjection;
import com.itplace.userapi.map.repository.projection.StoreClusterProjection;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.partner.entity.Partner;
import com.itplace.userapi.partner.repository.PartnerRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class StoreServiceImplTest {

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory();

    @Mock
    private StoreRepository storeRepository;

    @Mock
    private PartnerRepository partnerRepository;

    @Mock
    private PartnerBenefitCacheService partnerBenefitCacheService;

    @Mock
    private StoreSearchService storeSearchService;

    @Mock
    private StoreClusterCacheService storeClusterCacheService;

    @Mock
    private StoreClusterQueryService storeClusterQueryService;

    @Mock
    private MapClusterSnapshotCache mapClusterSnapshotCache;

    @Mock
    private StorePreviewQueryService storePreviewQueryService;

    @InjectMocks
    private StoreServiceImpl storeService;

    @ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    @ValueSource(strings = {"   "})
    void keywordSearchRejectsBlankKeywordBeforeExternalOrDatabaseSearch(String keyword) {
        assertThatThrownBy(() -> storeService.findNearbyByKeyword(37.5, 127.0, null, keyword, 37.5, 127.0))
                .isInstanceOf(com.itplace.userapi.map.exception.StoreKeywordException.class);

        org.mockito.Mockito.verifyNoInteractions(storeSearchService, storeRepository, partnerBenefitCacheService);
    }

    @Test
    void partnerSearchRejectsMissingPartnerWithoutSearchingStores() {
        when(partnerRepository.findByPartnerName("미등록 제휴처")).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> storeService.findNearbyByPartnerName(
                37.5, 127.0, "미등록 제휴처", 37.5, 127.0))
                .isInstanceOf(com.itplace.userapi.partner.exception.PartnerNotFoundException.class);

        org.mockito.Mockito.verifyNoInteractions(storeSearchService, storeRepository, partnerBenefitCacheService);
    }

    @Test
    void benefitCandidateSearchRejectsMissingPartnerSelectorBeforeRepositoryQueries() {
        assertThatThrownBy(() -> storeService.findNearbyByBenefitCandidate(
                37.5, 127.0, null, "  ", null, 20L, 37.5, 127.0))
                .isInstanceOf(com.itplace.userapi.map.exception.StoreKeywordException.class);

        org.mockito.Mockito.verifyNoInteractions(partnerRepository, storeRepository, storeSearchService,
                partnerBenefitCacheService);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void useCacheLoaderDirectly() {
        lenient().when(storeClusterCacheService.getOrLoad(anyString(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    Supplier<List<MapStoreClusterResponse>> loader = invocation.getArgument(1);
                    return loader.get();
                });
    }

    @Test
    void mobileRejectsDistantStoresBeforeLoadingTheirPartnerBenefits() {
        Partner nearPartner = Partner.builder().partnerId(10L).partnerName("GS25").build();
        Partner farPartner = Partner.builder().partnerId(20L).partnerName("CU").build();
        Store near = store(1L, "GS25 가까운점", nearPartner, point(127.0, 37.5));
        Store far = store(2L, "CU 먼점", farPartner, point(128.0, 38.5));
        when(storeSearchService.searchByKeyword("편의점", null))
                .thenReturn(new StoreSearchResult(List.of(), List.of(1L, 2L)));
        when(storeRepository.searchNearbyStoreIds(127.0, 37.5, null, "편의점")).thenReturn(List.of(1L, 2L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(1L, 2L))).thenReturn(List.of(near, far));
        TierBenefitDto lgu = TierBenefitDto.builder().carrier(Carrier.LGU).context("할인").build();
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L)))
                .thenReturn(Map.of(10L, List.of(new BenefitCacheDto(100L, "할인", List.of(lgu)))));
        assertThat(storeService.findNearbyForMobile(37.5, 127.0, 37.5, 127.0, 800,
                "LGU", null, "편의점", null)).extracting(r -> r.getStore().getStoreId()).containsExactly(1L);
        verify(partnerBenefitCacheService).getBenefitsBatch(List.of(10L));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "unknown", "ALL"})
    void mobileNullOrUnrecognizedCarrierKeepsAllCarriersAndStoresWithoutBenefits(String carrier) {
        mobileKeywordCandidatesWithMixedBenefits();

        var result = storeService.findNearbyForMobile(37.5, 127.0, 37.5, 127.0, 800,
                carrier, null, "편의점", null);

        assertThat(result).extracting(response -> response.getStore().getStoreId()).containsExactly(1L, 2L, 3L);
        assertThat(result.get(0).getTierBenefit()).extracting(TierBenefitDto::getCarrier)
                .containsExactly(Carrier.SKT, Carrier.LGU, null);
        assertThat(result.get(2).getTierBenefit()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"LGU", " lgu "})
    void mobileCarrierFilterRetainsUniversalTiersAndRejectsUnmatchedOrEmptyBenefits(String carrier) {
        mobileKeywordCandidatesWithMixedBenefits();

        var result = storeService.findNearbyForMobile(37.5, 127.0, 37.5, 127.0, 800,
                carrier, null, "편의점", null);

        assertThat(result).extracting(response -> response.getStore().getStoreId()).containsExactly(1L);
        assertThat(result.get(0).getTierBenefit()).extracting(TierBenefitDto::getCarrier)
                .containsExactly(Carrier.LGU, null);
    }

    @Test
    void mobilePartnerRadiusUsesUnroundedCenterDistanceBeforeBenefitLoading() {
        Partner partner = Partner.builder().partnerId(10L).partnerName("GS25").build();
        Store inside = store(1L, "GS25 경계 안", partner,
                point(127.0, 37.5 + Math.toDegrees(799.95 / 6_378_137.0)));
        Store outside = store(2L, "GS25 경계 밖", partner,
                point(127.0, 37.5 + Math.toDegrees(800.05 / 6_378_137.0)));
        when(partnerRepository.findByPartnerName("GS25")).thenReturn(java.util.Optional.of(partner));
        when(storeRepository.searchNearbyStoreIdsByPartnerId(127.0, 37.5, 10L)).thenReturn(List.of(1L, 2L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(1L, 2L))).thenReturn(List.of(inside, outside));
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L))).thenReturn(Map.of());

        // 지도 중심과 사용자 위치가 다르며, 두 후보 모두 표시용 반올림 거리로는 800m가 된다.
        var result = storeService.findNearbyForMobile(37.5, 127.0, 37.49, 127.0, 800,
                null, null, null, " GS25 ");

        assertThat(result).extracting(response -> response.getStore().getStoreId()).containsExactly(1L);
        assertThat(result.get(0).getDistance()).isGreaterThan(0.8);
    }

    @ParameterizedTest
    @CsvSource({"0,127", "37.5,0", "0,0"})
    void mobilePartnerBranchKeepsLegacyDistanceForValidZeroUserCoordinates(double userLat, double userLng) {
        Partner partner = Partner.builder().partnerId(10L).partnerName("GS25").build();
        Store near = store(1L, "GS25 강남점", partner, point(127.0, 37.5));
        when(partnerRepository.findByPartnerName("GS25")).thenReturn(java.util.Optional.of(partner));
        when(storeRepository.searchNearbyStoreIdsByPartnerId(127.0, 37.5, 10L)).thenReturn(List.of(1L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(1L))).thenReturn(List.of(near));
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L))).thenReturn(Map.of());
        when(partnerBenefitCacheService.getBenefits(10L)).thenReturn(List.of());

        double legacyDistance = storeService.findNearbyByPartnerName(37.5, 127.0, "GS25", userLat, userLng)
                .get(0).getDistance();
        var result = storeService.findNearbyForMobile(37.5, 127.0, userLat, userLng, 800,
                null, null, null, "GS25");

        assertThat(legacyDistance).isPositive();
        assertThat(result).singleElement().satisfies(response ->
                assertThat(response.getDistance()).isEqualTo(legacyDistance));
    }

    private void mobileKeywordCandidatesWithMixedBenefits() {
        Partner gs25 = Partner.builder().partnerId(10L).partnerName("GS25").build();
        Partner cu = Partner.builder().partnerId(20L).partnerName("CU").build();
        Partner seven = Partner.builder().partnerId(30L).partnerName("세븐일레븐").build();
        List<Long> ids = List.of(1L, 2L, 3L);
        when(storeSearchService.searchByKeyword("편의점", null))
                .thenReturn(new StoreSearchResult(List.of(), ids));
        when(storeRepository.searchNearbyStoreIds(127.0, 37.5, null, "편의점")).thenReturn(ids);
        when(storeRepository.findAllByStoreIdInWithPartner(ids)).thenReturn(List.of(
                store(1L, "GS25 강남점", gs25, point(127.0, 37.5)),
                store(2L, "CU 강남점", cu, point(127.0, 37.5)),
                store(3L, "세븐일레븐 강남점", seven, point(127.0, 37.5))));
        TierBenefitDto lgu = TierBenefitDto.builder().carrier(Carrier.LGU).context("LGU 할인").build();
        TierBenefitDto universal = TierBenefitDto.builder().context("통신사 공통 할인").build();
        TierBenefitDto skt = TierBenefitDto.builder().carrier(Carrier.SKT).context("SKT 할인").build();
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L, 20L, 30L))).thenReturn(Map.of(
                10L, List.of(new BenefitCacheDto(100L, "할인", List.of(lgu, universal, skt))),
                20L, List.of(new BenefitCacheDto(200L, "할인", List.of(skt))),
                30L, List.of()));
    }

    @Test
    void snapshotHitKeepsResponseContractAndAvoidsRedisViewportCacheAndDatabase() {
        when(mapClusterSnapshotCache.isEnabled()).thenReturn(true);
        var row = org.mockito.Mockito.mock(com.itplace.userapi.map.repository.projection.StoreClusterProjection.class);
        when(row.getClusterId()).thenReturn("a:7:TOWN:sample");
        when(row.getAdministrativeUnitType()).thenReturn("TOWN");
        when(row.getCount()).thenReturn(10L);
        when(mapClusterSnapshotCache.find("TOWN", 37.5, 37.6, 127, 127.1, null, 7))
                .thenReturn(java.util.Optional.of(List.of(row)));
        assertThat(storeService.findStoreClustersInView(37.6, 127.1, 37.5, 127, null, 7))
                .singleElement().satisfies(response -> {
                    assertThat(response.getClusterId()).isEqualTo("a:7:TOWN:sample");
                    assertThat(response.getTargetMapLevel()).isEqualTo(5);
                    assertThat(response.getCount()).isEqualTo(10L);
                });
        org.mockito.Mockito.verifyNoInteractions(storeClusterCacheService, storeClusterQueryService, storeRepository);
    }

    @Test
    void unavailableSnapshotUsesDatabaseDirectlyWithEffectiveAggregationUnit() {
        when(mapClusterSnapshotCache.isEnabled()).thenReturn(true);
        when(storeClusterQueryService.findStoreClustersInView(33, 39, 124, 130, null, 5, "CITY"))
                .thenReturn(List.of());
        assertThat(storeService.findStoreClustersInView(33, 124, 39, 130, null, 5)).isEmpty();
        org.mockito.Mockito.verify(storeClusterQueryService).findStoreClustersInView(33, 39, 124, 130, null, 5, "CITY");
        org.mockito.Mockito.verifyNoInteractions(storeClusterCacheService);
    }

    @Test
    void keywordSearchIncludesNearbyStoreOutsideElasticsearchCandidateWindow() {
        Partner partner = Partner.builder().partnerId(10L).partnerName("스타벅스").category("카페").build();
        Store nearby = store(1L, "스타벅스 근처점", partner, point(127.001, 37.50));
        Store distant = store(2L, "스타벅스 다른도시점", partner, point(128.0, 36.0));
        when(storeSearchService.searchByKeyword("스타벅스", null))
                .thenReturn(new StoreSearchResult(List.of(2L), List.of()));
        when(storeRepository.searchNearbyStoreIds(127.0, 37.5, null, "스타벅스")).thenReturn(List.of(1L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(1L, 2L))).thenReturn(List.of(distant, nearby));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList())).thenReturn(Map.of());
        assertThat(storeService.findNearbyByKeyword(37.5, 127.0, null, "스타벅스", 37.5, 127.0))
                .extracting(response -> response.getStore().getStoreId()).containsExactly(1L, 2L);
    }

    @Test
    void findNearbyPreviews_returnsFlatBenefitPreviewPayload() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("GS25")
                .image("https://example.com/gs25.png")
                .category("생활/편의")
                .build();
        Store store = store(1L, "GS25 강남점", partner, point(127.01, 37.50));
        store.setRoadAddress("서울 강남구 테헤란로 1");
        TierBenefitDto benefit = TierBenefitDto.builder()
                .benefitId(100L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_VIP)
                .context("1천원 할인")
                .build();

        when(storeRepository.findStoreIdsInRadius(37.50, 127.00, 1_000, 900))
                .thenReturn(List.of(1L));
        when(storeRepository.findAllByStoreIdInWithPartner(anyList()))
                .thenReturn(List.of(store));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.of(10L, List.of(new BenefitCacheDto(100L, "GS25 할인", List.of(benefit)))));

        List<MapStorePreviewResponse> result = storeService.findNearbyPreviews(
                37.50, 127.00, 1_000, 37.50, 127.00);

        assertThat(result).singleElement()
                .satisfies(preview -> {
                    assertThat(preview.getStoreId()).isEqualTo(1L);
                    assertThat(preview.getPartnerId()).isEqualTo(10L);
                    assertThat(preview.getStoreName()).isEqualTo("GS25 강남점");
                    assertThat(preview.getCategory()).isEqualTo("생활/편의");
                    assertThat(preview.getImage()).isEqualTo("https://example.com/gs25.png");
                    assertThat(preview.getRoadAddress()).isEqualTo("서울 강남구 테헤란로 1");
                    assertThat(preview.getTierBenefit()).containsExactly(benefit);
                });
        assertThat(MapStorePreviewResponse.class.getDeclaredFields())
                .extracting(java.lang.reflect.Field::getName)
                .doesNotContain("store", "partner", "business", "city", "town", "legalDong");
    }

    @Test
    void findNearbyPreviews_usesPostgisRadiusQueryForWideRadius() {
        when(storeRepository.findStoreIdsInRadius(37.50, 127.00, 20_000, 900))
                .thenReturn(List.of());

        List<MapStorePreviewResponse> result = storeService.findNearbyPreviews(
                37.50, 127.00, 20_000, 37.50, 127.00);

        assertThat(result).isEmpty();
        verify(storeRepository).findStoreIdsInRadius(37.50, 127.00, 20_000, 900);
    }

    @Test
    void findNearbyByBenefitCandidateLoadsAllCandidatePartnersInBatches() {
        Partner firstPartner = Partner.builder().partnerId(10L).partnerName("브랜드").category("카페").build();
        Partner secondPartner = Partner.builder().partnerId(20L).partnerName("브랜드").category("카페").build();
        Store firstStore = store(1L, "브랜드 강남점", firstPartner, point(127.001, 37.501));
        Store secondStore = store(2L, "브랜드 역삼점", secondPartner, point(127.002, 37.502));
        TierBenefitDto firstTier = TierBenefitDto.builder()
                .benefitId(100L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_VIP)
                .context("첫 번째 혜택")
                .build();
        TierBenefitDto secondTier = TierBenefitDto.builder()
                .benefitId(200L)
                .carrier(Carrier.KT)
                .grade(Grade.KT_VIP)
                .context("두 번째 혜택")
                .build();

        when(partnerRepository.findAllByPartnerName("브랜드"))
                .thenReturn(List.of(firstPartner, secondPartner));
        when(storeRepository.searchNearbyStoreIdsByPartnerIds(127.0, 37.5, List.of(10L, 20L)))
                .thenReturn(List.of(1L, 2L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(1L, 2L)))
                .thenReturn(List.of(firstStore, secondStore));
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L, 20L)))
                .thenReturn(Map.of(
                        10L, List.of(new BenefitCacheDto(100L, "첫 번째", List.of(firstTier))),
                        20L, List.of(new BenefitCacheDto(200L, "두 번째", List.of(secondTier)))
                ));

        List<StoreDetailResponse> result = storeService.findNearbyByBenefitCandidate(
                37.5,
                127.0,
                null,
                "브랜드",
                "카페",
                null,
                37.5,
                127.0
        );

        assertThat(result)
                .extracting(response -> response.getStore().getStoreId())
                .containsExactly(1L, 2L);
        verify(storeRepository).searchNearbyStoreIdsByPartnerIds(127.0, 37.5, List.of(10L, 20L));
        verify(partnerBenefitCacheService).getBenefitsBatch(List.of(10L, 20L));
        verify(storeRepository, never()).searchNearbyStoreIdsByPartnerId(
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                anyLong()
        );
    }


    @Test
    void findStoreClustersInView_returnsServerAggregatedClusters() {
        StoreClusterProjection firstCluster = cluster(
                "a:7:TOWN:one", "전체", "TOWN", "강남구", 37.501, 127.001, 44L);
        StoreClusterProjection secondCluster = cluster(
                "a:7:TOWN:two", "전체", "TOWN", "송파구", 37.502, 127.002, 27L);

        when(storeClusterQueryService.findStoreClustersInView(
                37.49, 37.52, 126.99, 127.02, null, 7, "TOWN"))
                .thenReturn(List.of(firstCluster, secondCluster));

        List<MapStoreClusterResponse> result = storeService.findStoreClustersInView(
                37.49, 126.99, 37.52, 127.02, null, 7);

        assertThat(result)
                .extracting(MapStoreClusterResponse::getClusterId)
                .containsExactly("a:7:TOWN:one", "a:7:TOWN:two");
        assertThat(result).first()
                .satisfies(cluster -> {
                    assertThat(cluster.getCategory()).isEqualTo("전체");
                    assertThat(cluster.getAdministrativeUnitType()).isEqualTo("TOWN");
                    assertThat(cluster.getAdministrativeUnitName()).isEqualTo("강남구");
                    assertThat(cluster.getTargetMapLevel()).isEqualTo(5);
                    assertThat(cluster.getLatitude()).isEqualTo(37.501);
                    assertThat(cluster.getLongitude()).isEqualTo(127.001);
                    assertThat(cluster.getCount()).isEqualTo(44L);
                });
        verify(partnerBenefitCacheService, never()).getBenefitsBatch(anyList());
    }

    @ParameterizedTest
    @CsvSource({
            "0, 1, LEGAL_DONG",
            "1, 1, LEGAL_DONG",
            "4, 4, LEGAL_DONG",
            "5, 5, LEGAL_DONG",
            "6, 6, TOWN",
            "7, 7, TOWN",
            "8, 8, TOWN",
            "9, 9, TOWN",
            "10, 10, CITY",
            "11, 11, CITY",
            "12, 12, CITY",
            "13, 13, CITY",
            "14, 14, CITY",
            "15, 14, CITY"
    })
    void findStoreClustersInView_selectsAdministrativeUnitAsMapZoomsOut(
            int mapLevel,
            int expectedMapLevel,
            String expectedAdministrativeUnitType
    ) {
        when(storeClusterQueryService.findStoreClustersInView(
                37.49,
                37.52,
                126.99,
                127.02,
                null,
                expectedMapLevel,
                expectedAdministrativeUnitType
        )).thenReturn(List.of());

        storeService.findStoreClustersInView(
                37.49,
                126.99,
                37.52,
                127.02,
                null,
                mapLevel
        );

        verify(storeClusterQueryService).findStoreClustersInView(
                37.49,
                37.52,
                126.99,
                127.02,
                null,
                expectedMapLevel,
                expectedAdministrativeUnitType
        );
    }

    @ParameterizedTest
    @CsvSource({
            "5, LEGAL_DONG, LEGAL_DONG, 4",
            "7, TOWN, TOWN, 5",
            "10, CITY, CITY, 9",
            "7, TOWN, GRID, 6",
            "7, TOWN, CITY, 6"
    })
    void findStoreClustersInView_targetsNextAvailableHierarchy(
            int mapLevel,
            String requestedAdministrativeUnitType,
            String returnedAdministrativeUnitType,
            int expectedTargetMapLevel
    ) {
        StoreClusterProjection projection = cluster(
                "cluster", "전체", returnedAdministrativeUnitType, "테스트 지역",
                37.5, 127.0, 10L);
        when(storeClusterQueryService.findStoreClustersInView(
                37.49,
                37.52,
                126.99,
                127.02,
                null,
                mapLevel,
                requestedAdministrativeUnitType
        )).thenReturn(List.of(projection));

        List<MapStoreClusterResponse> result = storeService.findStoreClustersInView(
                37.49, 126.99, 37.52, 127.02, null, mapLevel);

        assertThat(result).singleElement()
                .extracting(MapStoreClusterResponse::getTargetMapLevel)
                .isEqualTo(expectedTargetMapLevel);
    }

    @ParameterizedTest
    @CsvSource({
            "37.4, 37.8, 126.7, 127.2, TOWN",
            "33.0, 39.0, 124.0, 132.0, CITY"
    })
    void findStoreClustersInView_coarsensUnitWhenBoundsOutgrowRequestedLevel(
            double minLat,
            double maxLat,
            double minLng,
            double maxLng,
            String expectedAdministrativeUnitType
    ) {
        when(storeClusterQueryService.findStoreClustersInView(
                minLat,
                maxLat,
                minLng,
                maxLng,
                null,
                5,
                expectedAdministrativeUnitType
        )).thenReturn(List.of());

        storeService.findStoreClustersInView(
                minLat, minLng, maxLat, maxLng, null, 5);

        verify(storeClusterQueryService).findStoreClustersInView(
                minLat,
                maxLat,
                minLng,
                maxLng,
                null,
                5,
                expectedAdministrativeUnitType
        );
    }

    @Test
    void findStoresInViewPreviews_usesProjectionRowsWithoutReloadingStoreEntities() {
        TierBenefitDto benefit = TierBenefitDto.builder()
                .benefitId(100L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_VIP)
                .context("1천원 할인")
                .build();
        StorePreviewProjection farPreview = preview(
                1L,
                10L,
                "GS25 강남점",
                "GS25",
                "생활/편의",
                "https://example.com/gs25.png",
                37.510,
                127.010,
                "서울 강남구 역삼동",
                "테헤란로",
                "서울 강남구 테헤란로 1",
                "06234",
                true
        );
        StorePreviewProjection nearPreview = preview(
                2L,
                10L,
                "GS25 역삼점",
                "GS25",
                "생활/편의",
                "https://example.com/gs25.png",
                37.501,
                127.001,
                "서울 강남구 역삼동",
                "테헤란로",
                "서울 강남구 테헤란로 2",
                "06235",
                false
        );

        when(storePreviewQueryService.findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 900))
                .thenReturn(List.of(farPreview, nearPreview));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.of(10L, List.of(new BenefitCacheDto(100L, "GS25 오프라인 혜택", List.of(benefit)))));

        List<MapStorePreviewResponse> result = storeService.findStoresInViewPreviews(
                37.49, 126.99, 37.52, 127.02, null, 37.50, 127.00, 900, true);

        assertThat(result)
                .extracting(MapStorePreviewResponse::getStoreId)
                .containsExactly(2L, 1L);
        assertThat(result).first()
                .satisfies(preview -> {
                    assertThat(preview.getPartnerId()).isEqualTo(10L);
                    assertThat(preview.getPartnerName()).isEqualTo("GS25");
                    assertThat(preview.getRoadAddress()).isEqualTo("서울 강남구 테헤란로 2");
                    assertThat(preview.getTierBenefit()).containsExactly(benefit);
                });
        verify(storeRepository, never()).findAllByStoreIdInWithPartner(anyList());
    }

    @Test
    void singleQueryViewportOptInUsesPreparedBenefitsWithoutSeparateLoader() {
        ReflectionTestUtils.setField(storeService, "storePreviewSingleQueryEnabled", true);
        StorePreviewProjection preview = preview(
                1L, 10L, "GS25 매장", "GS25", "생활/편의", null,
                37.501, 127.001, null, null, null, null, true);
        var lookup = new StorePreviewQueryService.StorePreviewLookup(
                List.of(preview), Map.of(10L, List.of(new BenefitCacheDto(100L, "혜택", List.of()))));
        when(storePreviewQueryService.findStorePreviewsInViewSingleQuery(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300)).thenReturn(lookup);

        MapStorePreviewBatchResponse result = storeService.findStoresInViewPreviewBatch(
                37.49, 126.99, 37.52, 127.02, null, 300);

        assertThat(result.getStores()).extracting(MapStorePreviewBatchResponse.StorePreview::getStoreId)
                .containsExactly(1L);
        assertThat(result.getPartners()).singleElement().satisfies(partner ->
                assertThat(partner.getPartnerId()).isEqualTo(10L));
        verify(storePreviewQueryService).findStorePreviewsInViewSingleQuery(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300);
        verify(storePreviewQueryService, never()).findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300);
        verify(partnerBenefitCacheService, never()).getBenefitsBatch(anyList());
    }

    @Test
    void snapshotViewportOptInUsesPreparedBenefitsWithoutSeparateLoader() {
        ReflectionTestUtils.setField(storeService, "partnerBenefitSnapshotEnabled", true);
        StorePreviewProjection preview = preview(
                1L, 10L, "GS25 매장", "GS25", "생활/편의", null,
                37.501, 127.001, null, null, null, null, true);
        var lookup = new StorePreviewQueryService.StorePreviewLookup(
                List.of(preview), Map.of(10L, List.of(new BenefitCacheDto(100L, "혜택", List.of()))));
        when(storePreviewQueryService.findStorePreviewsInViewWithSnapshots(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300)).thenReturn(lookup);

        MapStorePreviewBatchResponse result = storeService.findStoresInViewPreviewBatch(
                37.49, 126.99, 37.52, 127.02, null, 300);

        assertThat(result.getStores()).extracting(MapStorePreviewBatchResponse.StorePreview::getStoreId)
                .containsExactly(1L);
        assertThat(result.getPartners()).singleElement().satisfies(partner ->
                assertThat(partner.getPartnerId()).isEqualTo(10L));
        verify(storePreviewQueryService).findStorePreviewsInViewWithSnapshots(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300);
        verify(storePreviewQueryService, never()).findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300);
        verify(partnerBenefitCacheService, never()).getBenefitsBatch(anyList());
    }

    @Test
    void joinedReadViewportBatchUsesPreparedBenefitsWithoutSeparateLoader() {
        ReflectionTestUtils.setField(storeService, "storePreviewBenefitReadMode", "joined-read");
        StorePreviewProjection preview = preview(
                1L, 10L, "GS25 매장", "GS25", "생활/편의", null,
                37.501, 127.001, null, null, null, null, true);
        var lookup = new StorePreviewQueryService.StorePreviewLookup(
                List.of(preview), Map.of(10L, List.of(new BenefitCacheDto(100L, "혜택", List.of()))));
        when(storePreviewQueryService.findStorePreviewsInViewWithBenefits(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300)).thenReturn(lookup);

        MapStorePreviewBatchResponse result = storeService.findStoresInViewPreviewBatch(
                37.49, 126.99, 37.52, 127.02, null, 300);

        assertThat(result.getStores()).extracting(MapStorePreviewBatchResponse.StorePreview::getStoreId)
                .containsExactly(1L);
        assertThat(result.getPartners()).singleElement().satisfies(partner ->
                assertThat(partner.getPartnerId()).isEqualTo(10L));
        verify(storePreviewQueryService).findStorePreviewsInViewWithBenefits(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300);
        verify(storePreviewQueryService, never()).findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300);
        verify(partnerBenefitCacheService, never()).getBenefitsBatch(anyList());
    }

    @Test
    void joinedReadPageDispatchKeepsSentinelAndUsesOnlyPreparedBenefitMap() {
        ReflectionTestUtils.setField(storeService, "storePreviewSingleQueryEnabled", true);
        ReflectionTestUtils.setField(storeService, "storePreviewBenefitReadMode", "joined-read");
        StorePreviewProjection visible = preview(
                41L, 10L, "GS25 visible", "GS25", "생활/편의", null,
                37.501, 127.001, null, null, null, null, true);
        StorePreviewProjection sentinel = preview(
                42L, 20L, "CU sentinel", "CU", "생활/편의", null,
                37.502, 127.002, null, null, null, null, true);
        var lookup = new StorePreviewQueryService.StorePreviewLookup(
                List.of(visible, sentinel), Map.of(10L, List.of(new BenefitCacheDto(100L, "혜택", List.of()))));
        when(storePreviewQueryService.findStorePreviewPageInViewWithBenefits(
                37.49, 37.52, 126.99, 127.02, null, 40L, 1)).thenReturn(lookup);

        var result = storeService.findStoresInViewPreviewPage(
                37.49, 126.99, 37.52, 127.02, null, 1, 40L);

        assertThat(result.getStores()).extracting(MapStorePreviewBatchResponse.StorePreview::getStoreId)
                .containsExactly(41L);
        assertThat(result.isHasMore()).isTrue();
        assertThat(result.getNextCursor()).isEqualTo(41L);
        verify(partnerBenefitCacheService, never()).getBenefitsBatch(anyList());
    }


    @Test
    void findStoresInViewPreviews_skipsBenefitCacheWhenBenefitsExcluded() {
        ReflectionTestUtils.setField(storeService, "storePreviewBenefitReadMode", "joined-read");
        StorePreviewProjection preview = preview(
                1L,
                10L,
                "GS25 강남점",
                "GS25",
                "생활/편의",
                "https://example.com/gs25.png",
                37.501,
                127.001,
                "서울 강남구 역삼동",
                "테헤란로",
                "서울 강남구 테헤란로 1",
                "06234",
                true
        );

        when(storePreviewQueryService.findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 900))
                .thenReturn(List.of(preview));

        List<MapStorePreviewResponse> result = storeService.findStoresInViewPreviews(
                37.49, 126.99, 37.52, 127.02, null, 37.50, 127.00, 900, false);

        assertThat(result).singleElement()
                .satisfies(storePreview -> assertThat(storePreview.getTierBenefit()).isEmpty());
        verify(partnerBenefitCacheService, never()).getBenefitsBatch(anyList());
    }

    @Test
    void findStoresInViewPreviewBatch_deduplicatesPartnerBenefitsAcrossStores() {
        TierBenefitDto benefit = TierBenefitDto.builder()
                .benefitId(100L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_VIP)
                .context("1천원 할인")
                .build();
        StorePreviewProjection first = preview(
                1L, 10L, "GS25 강남점", "GS25", "생활/편의", "https://example.com/gs25.png",
                37.501, 127.001, "서울 강남구 역삼동", "테헤란로",
                "서울 강남구 테헤란로 1", "06234", true
        );
        StorePreviewProjection second = preview(
                2L, 10L, "GS25 역삼점", "GS25", "생활/편의", "https://example.com/gs25.png",
                37.502, 127.002, "서울 강남구 역삼동", "테헤란로",
                "서울 강남구 테헤란로 2", "06235", false
        );

        when(storePreviewQueryService.findStorePreviewsInView(
                37.49, 37.52, 126.99, 127.02, 37.505, 127.005, null, 300))
                .thenReturn(List.of(first, second));
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L)))
                .thenReturn(Map.of(10L,
                        List.of(new BenefitCacheDto(100L, "GS25 오프라인 혜택", List.of(benefit)))));

        MapStorePreviewBatchResponse result = storeService.findStoresInViewPreviewBatch(
                37.49, 126.99, 37.52, 127.02, null, 300);

        assertThat(result.getStores())
                .extracting(MapStorePreviewBatchResponse.StorePreview::getStoreId)
                .containsExactly(1L, 2L);
        assertThat(result.getPartners()).singleElement()
                .satisfies(partner -> {
                    assertThat(partner.getPartnerId()).isEqualTo(10L);
                    assertThat(partner.getPartnerName()).isEqualTo("GS25");
                    assertThat(partner.getTierBenefit()).containsExactly(benefit);
                });
        verify(partnerBenefitCacheService).getBenefitsBatch(List.of(10L));
        verify(storeRepository, never()).findAllByStoreIdInWithPartner(anyList());
    }

    @Test
    void findNearbyByCategory_returnsStoresSortedByDistance() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("카페 파트너")
                .category("카페")
                .build();
        Store farStore = store(1L, "카페 파트너 먼 매장", partner, point(127.10, 37.50));
        Store nearStore = store(2L, "카페 파트너 가까운 매장", partner, point(127.01, 37.50));

        when(storeRepository.findStoreIdsByCategoryWithinRadius("카페", 37.50, 127.00, 10_000, 900))
                .thenReturn(List.of(1L, 2L));
        when(storeRepository.findAllByStoreIdInWithPartner(anyList()))
                .thenReturn(List.of(farStore, nearStore));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.<Long, List<BenefitCacheDto>>of());

        List<StoreDetailResponse> result = storeService.findNearbyByCategory(
                37.50, 127.00, 10_000, "카페", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getStore().getStoreId())
                .containsExactly(2L, 1L);
        assertThat(result)
                .extracting(StoreDetailResponse::getDistance)
                .isSorted();
    }


    @Test
    void findNearby_fetchesBoundedCandidateWindowAndSamplesFinalLimitInServer() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("GS25")
                .category("생활/편의")
                .build();
        List<Long> candidateIds = IntStream.rangeClosed(1, 450)
                .mapToObj(Long::valueOf)
                .toList();

        when(storeRepository.findStoreIdsInRadius(37.50, 127.00, 1_000, 900))
                .thenReturn(candidateIds);
        when(storeRepository.findAllByStoreIdInWithPartner(anyList()))
                .thenAnswer(invocation -> {
                    List<Long> selectedIds = invocation.getArgument(0);
                    return selectedIds.stream()
                            .map(id -> store(id, "GS25 " + id, partner, point(127.00, 37.50)))
                            .toList();
                });
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.<Long, List<BenefitCacheDto>>of());

        List<StoreDetailResponse> result = storeService.findNearby(
                37.50, 127.00, 1_000, 37.50, 127.00);

        ArgumentCaptor<List<Long>> selectedIdsCaptor = ArgumentCaptor.forClass(List.class);
        verify(storeRepository).findAllByStoreIdInWithPartner(selectedIdsCaptor.capture());
        assertThat(selectedIdsCaptor.getValue()).hasSize(300);
        assertThat(candidateIds).containsAll(selectedIdsCaptor.getValue());
        assertThat(result).hasSize(300);
    }

    @Test
    void findNearby_usesPostgisRadiusQueryForWideRadius() {
        when(storeRepository.findStoreIdsInRadius(37.50, 127.00, 20_000, 900))
                .thenReturn(List.of());

        List<StoreDetailResponse> result = storeService.findNearby(
                37.50, 127.00, 20_000, 37.50, 127.00);

        assertThat(result).isEmpty();
        verify(storeRepository).findStoreIdsInRadius(37.50, 127.00, 20_000, 900);
    }

    @Test
    void findNearbyByKeyword_fallsBackToDatabaseSearchWhenElasticSearchFails() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("카페 파트너")
                .category("카페")
                .build();
        Store store = store(3L, "카페 파트너 매장", partner, point(127.01, 37.50));

        when(storeSearchService.searchByKeyword("카페", null))
                .thenThrow(new RuntimeException("elasticsearch unavailable"));
        when(storeRepository.searchNearbyStoreIds(127.00, 37.50, null, "카페"))
                .thenReturn(List.of(3L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(3L)))
                .thenReturn(List.of(store));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.<Long, List<BenefitCacheDto>>of());

        List<StoreDetailResponse> result = storeService.findNearbyByKeyword(
                37.50, 127.00, null, "카페", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getStore().getStoreId())
                .containsExactly(3L);
    }

    @Test
    void postgresKeywordPreviewSearchSkipsElasticAndPreservesEligibleStoreOrder() {
        storeService.setSearchProvider("postgres");
        Partner partner = Partner.builder().partnerId(10L).partnerName("GS25").category("생활/편의").build();
        Store first = store(1L, "GS25 첫 매장", partner, point(127.01, 37.50));
        Store second = store(2L, "GS25 둘째 매장", partner, point(127.02, 37.50));
        when(storePreviewQueryService.searchEligibleNearbyStoreIds(127.00, 37.50, null, "GS25"))
                .thenReturn(List.of(2L, 1L));
        when(storeRepository.findEligibleByStoreIdInWithPartner(List.of(2L, 1L)))
                .thenReturn(List.of(first, second));
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(10L))).thenReturn(Map.of());

        MapStorePreviewBatchResponse result = storeService.findNearbyByKeywordPreviewBatch(
                37.50, 127.00, null, "GS25", 37.50, 127.00);

        assertThat(result.getStores()).extracting(MapStorePreviewBatchResponse.StorePreview::getStoreId)
                .containsExactly(2L, 1L);
        verify(storePreviewQueryService).searchEligibleNearbyStoreIds(127.00, 37.50, null, "GS25");
        verify(storeRepository).findEligibleByStoreIdInWithPartner(List.of(2L, 1L));
        org.mockito.Mockito.verifyNoInteractions(storeSearchService);
    }

    @Test
    void findNearbyByKeyword_fallsBackToDatabaseSearchWhenElasticSearchReturnsEmptyResult() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("더벤티")
                .category("카페")
                .build();
        Store nearestStore = store(5L, "더벤티 강남점", partner, point(127.01, 37.50));
        Store fartherStore = store(4L, "더벤티 역삼점", partner, point(127.02, 37.50));

        when(storeSearchService.searchByKeyword("더벤티", null))
                .thenReturn(new StoreSearchResult(List.of(), List.of()));
        when(storeRepository.searchNearbyStoreIds(127.00, 37.50, null, "더벤티"))
                .thenReturn(List.of(5L, 4L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(5L, 4L)))
                .thenReturn(List.of(fartherStore, nearestStore));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.<Long, List<BenefitCacheDto>>of());

        List<StoreDetailResponse> result = storeService.findNearbyByKeyword(
                37.50, 127.00, null, " 더벤티 ", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getStore().getStoreId())
                .containsExactly(5L, 4L);
    }

    @Test
    void findNearbyByKeyword_fallsBackToDatabaseSearchWhenElasticSearchIdsAreStale() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("스타벅스")
                .category("카페")
                .build();
        Store store = store(6L, "스타벅스 역삼점", partner, point(127.01, 37.50));

        when(storeSearchService.searchByKeyword("스타벅스", "카페"))
                .thenReturn(new StoreSearchResult(List.of(999L), List.of()));
        when(storeRepository.searchNearbyStoreIds(127.00, 37.50, "카페", "스타벅스"))
                .thenReturn(List.of(6L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(6L, 999L)))
                .thenReturn(List.of(store));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.<Long, List<BenefitCacheDto>>of());

        List<StoreDetailResponse> result = storeService.findNearbyByKeyword(
                37.50, 127.00, "카페", "스타벅스", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getStore().getStoreId())
                .containsExactly(6L);
    }

    @Test
    void findNearbyByKeyword_doesNotPrioritizeUnrelatedBrandTokenMatch() {
        Partner seoulLand = Partner.builder()
                .partnerId(21L)
                .partnerName("서울랜드")
                .category("액티비티")
                .build();
        Partner fancyLand = Partner.builder()
                .partnerId(22L)
                .partnerName("팬시랜드")
                .category("문구")
                .build();
        Store seoulLandStore = store(21L, "서울랜드 본점", seoulLand, point(127.04, 37.50));
        Store fancyLandStore = store(22L, "팬시랜드 문구", fancyLand, point(127.01, 37.50));

        when(storeSearchService.searchByKeyword("팬시랜드", null))
                .thenReturn(new StoreSearchResult(List.of(21L), List.of(22L)));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(21L, 22L)))
                .thenReturn(List.of(seoulLandStore, fancyLandStore));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.of(
                        21L, List.of(new BenefitCacheDto(21L, "서울랜드 자유이용권", List.of())),
                        22L, List.of(new BenefitCacheDto(22L, "팬시랜드 문구 할인", List.of()))
                ));

        List<StoreDetailResponse> result = storeService.findNearbyByKeyword(
                37.50, 127.00, null, "팬시랜드", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getPartner().getPartnerName())
                .containsExactly("팬시랜드");
    }

    @Test
    void findNearbyByKeyword_fallsBackWhenElasticSearchOnlyReturnsUnrelatedBrandTokenMatch() {
        Partner seoulLand = Partner.builder()
                .partnerId(21L)
                .partnerName("서울랜드")
                .category("액티비티")
                .build();
        Partner fancyLand = Partner.builder()
                .partnerId(22L)
                .partnerName("팬시랜드")
                .category("문구")
                .build();
        Store seoulLandStore = store(21L, "서울랜드 본점", seoulLand, point(127.04, 37.50));
        Store fancyLandStore = store(22L, "팬시랜드 문구", fancyLand, point(127.01, 37.50));

        when(storeSearchService.searchByKeyword("팬시랜드", null))
                .thenReturn(new StoreSearchResult(List.of(21L), List.of()));
        when(storeRepository.searchNearbyStoreIds(127.00, 37.50, null, "팬시랜드"))
                .thenReturn(List.of(22L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(22L, 21L)))
                .thenReturn(List.of(fancyLandStore, seoulLandStore));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.of(22L, List.of(new BenefitCacheDto(22L, "팬시랜드 문구 할인", List.of()))));

        List<StoreDetailResponse> result = storeService.findNearbyByKeyword(
                37.50, 127.00, null, "팬시랜드", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getPartner().getPartnerName())
                .containsExactly("팬시랜드");
    }


    @Test
    void findNearbyByKeyword_filtersStaleStorePartnerRowsInDatabaseFallback() {
        Partner seoulLand = Partner.builder()
                .partnerId(21L)
                .partnerName("서울랜드")
                .category("액티비티")
                .build();
        Store staleFancyLandStore = store(22L, "팬시랜드 문구", seoulLand, point(127.01, 37.50));

        when(storeSearchService.searchByKeyword("팬시랜드", null))
                .thenReturn(new StoreSearchResult(List.of(), List.of()));
        when(storeRepository.searchNearbyStoreIds(127.00, 37.50, null, "팬시랜드"))
                .thenReturn(List.of(22L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(22L)))
                .thenReturn(List.of(staleFancyLandStore));

        List<StoreDetailResponse> result = storeService.findNearbyByKeyword(
                37.50, 127.00, null, "팬시랜드", 37.50, 127.00);

        assertThat(result).isEmpty();
    }

    @Test
    void findNearbyByPartnerName_filtersStaleStoreRowsBeforeAttachingBenefits() {
        Partner seoulSky = Partner.builder()
                .partnerId(31L)
                .partnerName("서울스카이")
                .category("액티비티")
                .build();
        Store staleSkyStore = store(31L, "박사콜스카이", seoulSky, point(127.01, 37.50));
        Store validSkyStore = store(32L, "롯데월드타워 서울스카이", seoulSky, point(127.02, 37.51));
        TierBenefitDto benefit = TierBenefitDto.builder()
                .benefitId(31L)
                .carrier(Carrier.KT)
                .grade(Grade.KT_VIP)
                .context("서울스카이 할인")
                .build();

        when(partnerRepository.findByPartnerName("서울스카이")).thenReturn(java.util.Optional.of(seoulSky));
        when(storeRepository.searchNearbyStoreIdsByPartnerId(127.00, 37.50, 31L))
                .thenReturn(List.of(31L, 32L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(31L, 32L)))
                .thenReturn(List.of(validSkyStore, staleSkyStore));
        when(partnerBenefitCacheService.getBenefits(31L))
                .thenReturn(List.of(new BenefitCacheDto(31L, "서울스카이 혜택", List.of(benefit))));

        List<StoreDetailResponse> result = storeService.findNearbyByPartnerName(
                37.50, 127.00, "서울스카이", 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getStore().getStoreName())
                .containsExactly("롯데월드타워 서울스카이");
    }

    @Test
    void findNearbyByBenefitCandidate_filtersBenefitsBySelectedBenefitId() {
        Partner cafeSwarovski = Partner.builder()
                .partnerId(41L)
                .partnerName("스와로브스키")
                .category("카페")
                .build();
        Store cafeStore = store(41L, "카페 스와로브스키 코엑스점", cafeSwarovski, point(127.01, 37.50));
        TierBenefitDto selectedBenefit = TierBenefitDto.builder()
                .benefitId(410L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_VIP)
                .context("카페 스와로브스키 음료 할인")
                .build();
        TierBenefitDto otherBenefit = TierBenefitDto.builder()
                .benefitId(411L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_VIP)
                .context("스와로브스키 다른 혜택")
                .build();

        when(partnerRepository.findByPartnerId(41L)).thenReturn(java.util.Optional.of(cafeSwarovski));
        when(storeRepository.searchNearbyStoreIdsByPartnerIds(127.00, 37.50, List.of(41L)))
                .thenReturn(List.of(41L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(41L)))
                .thenReturn(List.of(cafeStore));
        when(partnerBenefitCacheService.getBenefitsBatch(List.of(41L)))
                .thenReturn(Map.of(41L, List.of(
                                new BenefitCacheDto(410L, "카페 스와로브스키 혜택", List.of(selectedBenefit)),
                                new BenefitCacheDto(411L, "스와로브스키 기타 혜택", List.of(otherBenefit))
                        )));

        List<StoreDetailResponse> result = storeService.findNearbyByBenefitCandidate(
                37.50, 127.00, 41L, "스와로브스키", "카페", 410L, 37.50, 127.00);

        assertThat(result)
                .singleElement()
                .satisfies(response -> {
                    assertThat(response.getStore().getStoreName()).isEqualTo("카페 스와로브스키 코엑스점");
                    assertThat(response.getTierBenefit())
                            .extracting(TierBenefitDto::getBenefitId)
                            .containsExactly(410L);
                });
    }

    @Test
    void findNearbyByCategory_removesDuplicateTierBenefitsFromMultipleBenefits() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("카페 파트너")
                .category("카페")
                .build();
        Store store = store(4L, "카페 파트너 매장", partner, point(127.01, 37.50));
        TierBenefitDto lguVip = TierBenefitDto.builder()
                .benefitId(1L)
                .carrier(Carrier.LGU)
                .grade(Grade.VIP)
                .context("아메리카노 10% 할인")
                .build();
        TierBenefitDto lguVvip = TierBenefitDto.builder()
                .benefitId(1L)
                .carrier(Carrier.LGU)
                .grade(Grade.VVIP)
                .context("아메리카노 10% 할인")
                .build();

        when(storeRepository.findStoreIdsByCategoryWithinRadius("카페", 37.50, 127.00, 10_000, 900))
                .thenReturn(List.of(4L));
        when(storeRepository.findAllByStoreIdInWithPartner(anyList()))
                .thenReturn(List.of(store));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.of(10L, List.of(
                        new BenefitCacheDto(1L, "중복 혜택 A", List.of(lguVip, lguVvip)),
                        new BenefitCacheDto(2L, "중복 혜택 B", List.of(lguVip))
                )));

        List<StoreDetailResponse> result = storeService.findNearbyByCategory(
                37.50, 127.00, 10_000, "카페", 37.50, 127.00);

        assertThat(result).singleElement()
                .extracting(StoreDetailResponse::getTierBenefit)
                .satisfies(tierBenefits -> assertThat(tierBenefits).containsExactly(lguVip, lguVvip));
        assertThat(result.get(0).getTierBenefit())
                .extracting(TierBenefitDto::getBenefitId)
                .containsExactly(1L, 1L);
    }

    @Test
    void findNearbyByCategory_keepsOfflineBenefitsForAllCarriers() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("파스쿠찌")
                .category("카페")
                .build();
        Store store = store(7L, "파스쿠찌 강남점", partner, point(127.01, 37.50));
        TierBenefitDto skt = TierBenefitDto.builder()
                .benefitId(1L)
                .carrier(Carrier.SKT)
                .grade(Grade.SKT_GOLD)
                .context("SKT 골드 할인")
                .build();
        TierBenefitDto kt = TierBenefitDto.builder()
                .benefitId(2L)
                .carrier(Carrier.KT)
                .grade(Grade.KT_VIP)
                .context("KT VIP 할인")
                .build();
        TierBenefitDto lgu = TierBenefitDto.builder()
                .benefitId(3L)
                .carrier(Carrier.LGU)
                .grade(Grade.VIP)
                .context("LGU VIP 할인")
                .build();

        when(storeRepository.findStoreIdsByCategoryWithinRadius("카페", 37.50, 127.00, 10_000, 900))
                .thenReturn(List.of(7L));
        when(storeRepository.findAllByStoreIdInWithPartner(anyList()))
                .thenReturn(List.of(store));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.of(10L, List.of(
                        new BenefitCacheDto(1L, "SKT 오프라인 혜택", List.of(skt)),
                        new BenefitCacheDto(2L, "KT 오프라인 혜택", List.of(kt)),
                        new BenefitCacheDto(3L, "LGU 오프라인 혜택", List.of(lgu))
                )));

        List<StoreDetailResponse> result = storeService.findNearbyByCategory(
                37.50, 127.00, 10_000, "카페", 37.50, 127.00);

        assertThat(result).singleElement()
                .extracting(StoreDetailResponse::getTierBenefit)
                .satisfies(tierBenefits -> assertThat(tierBenefits).containsExactly(skt, kt, lgu));
    }


    @Test
    void findNearbyDistributedForMap_usesSingleDeterministicGridQuery() {
        Partner partner = Partner.builder()
                .partnerId(10L)
                .partnerName("GS25")
                .category("생활/편의")
                .build();
        Store northWestStore = store(101L, "GS25 북서점", partner, point(126.98, 37.53));
        Store southEastStore = store(102L, "GS25 남동점", partner, point(127.04, 37.47));
        when(storeRepository.findDistributedStoreIdsWithinRadius(
                org.mockito.ArgumentMatchers.<String>isNull(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.eq(12),
                org.mockito.ArgumentMatchers.eq(300)
        )).thenReturn(List.of(101L, 102L));
        when(storeRepository.findAllByStoreIdInWithPartner(List.of(101L, 102L)))
                .thenReturn(List.of(northWestStore, southEastStore));
        when(partnerBenefitCacheService.getBenefitsBatch(anyList()))
                .thenReturn(Map.<Long, List<BenefitCacheDto>>of());

        List<StoreDetailResponse> result = storeService.findNearbyDistributedForMap(
                37.50, 127.00, 5_000, null, 37.50, 127.00);

        assertThat(result)
                .extracting(response -> response.getStore().getStoreId())
                .containsExactlyInAnyOrder(101L, 102L);
        org.mockito.Mockito.verify(storeRepository)
                .findDistributedStoreIdsWithinRadius(
                        org.mockito.ArgumentMatchers.<String>isNull(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.anyDouble(),
                        org.mockito.ArgumentMatchers.eq(12),
                        org.mockito.ArgumentMatchers.eq(300)
                );
        verify(storeRepository).findAllByStoreIdInWithPartner(List.of(101L, 102L));
    }


    private static StoreClusterProjection cluster(
            String clusterId,
            String category,
            String administrativeUnitType,
            String administrativeUnitName,
            Double latitude,
            Double longitude,
            Long count
    ) {
        return new StoreClusterProjection() {
            @Override
            public String getClusterId() {
                return clusterId;
            }

            @Override
            public String getCategory() {
                return category;
            }

            @Override
            public String getAdministrativeUnitType() {
                return administrativeUnitType;
            }

            @Override
            public String getAdministrativeUnitName() {
                return administrativeUnitName;
            }

            @Override
            public Double getLatitude() {
                return latitude;
            }

            @Override
            public Double getLongitude() {
                return longitude;
            }

            @Override
            public Long getCount() {
                return count;
            }
        };
    }

    private static StorePreviewProjection preview(
            Long storeId,
            Long partnerId,
            String storeName,
            String partnerName,
            String category,
            String image,
            Double latitude,
            Double longitude,
            String address,
            String roadName,
            String roadAddress,
            String postCode,
            Boolean hasCoupon
    ) {
        return previewWithBusiness(
                storeId,
                partnerId,
                storeName,
                "business",
                partnerName,
                category,
                image,
                latitude,
                longitude,
                address,
                roadName,
                roadAddress,
                postCode,
                hasCoupon
        );
    }

    private static StorePreviewProjection previewWithBusiness(
            Long storeId,
            Long partnerId,
            String storeName,
            String business,
            String partnerName,
            String category,
            String image,
            Double latitude,
            Double longitude,
            String address,
            String roadName,
            String roadAddress,
            String postCode,
            Boolean hasCoupon
    ) {
        return new StorePreviewProjection() {
            @Override
            public Long getStoreId() {
                return storeId;
            }

            @Override
            public Long getPartnerId() {
                return partnerId;
            }

            @Override
            public String getStoreName() {
                return storeName;
            }

            @Override
            public String getBusiness() {
                return business;
            }

            @Override
            public String getPartnerName() {
                return partnerName;
            }

            @Override
            public String getCategory() {
                return category;
            }

            @Override
            public String getImage() {
                return image;
            }

            @Override
            public Double getLatitude() {
                return latitude;
            }

            @Override
            public Double getLongitude() {
                return longitude;
            }

            @Override
            public String getAddress() {
                return address;
            }

            @Override
            public String getRoadName() {
                return roadName;
            }

            @Override
            public String getRoadAddress() {
                return roadAddress;
            }

            @Override
            public String getPostCode() {
                return postCode;
            }

            @Override
            public Boolean getHasCoupon() {
                return hasCoupon;
            }
        };
    }

    private static Store store(long id, String name, Partner partner, Point location) {
        return Store.builder()
                .storeId(id)
                .storeName(name)
                .business("business")
                .partner(partner)
                .location(location)
                .build();
    }

    private static Point point(double lng, double lat) {
        return GEOMETRY_FACTORY.createPoint(new Coordinate(lng, lat));
    }
}
