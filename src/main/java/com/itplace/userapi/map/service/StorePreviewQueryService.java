package com.itplace.userapi.map.service;

import com.itplace.userapi.map.dto.BenefitCacheDto;
import com.itplace.userapi.map.repository.StoreRepository;
import com.itplace.userapi.map.repository.StorePreviewSingleQueryRepository;
import com.itplace.userapi.map.repository.projection.StorePreviewProjection;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StorePreviewQueryService {

    private final StoreRepository storeRepository;
    private final EntityManager entityManager;
    private final PartnerBenefitCacheService partnerBenefitCacheService;
    private final StorePreviewSingleQueryRepository singleQueryRepository;
    private final PartnerBenefitSnapshotStore snapshotStore;

    @Transactional(readOnly = true, timeout = 5)
    public List<Long> searchEligibleNearbyStoreIds(double lng, double lat, String category, String keyword) {
        // 짧은 검색어와 브랜드 검색의 후보 수 차이를 반영한다. 설정은 이 DB 조회에서만 유지한다.
        entityManager.createNativeQuery("SET LOCAL plan_cache_mode = force_custom_plan").executeUpdate();
        return storeRepository.searchEligibleNearbyStoreIds(lng, lat, category, keyword);
    }

    /**
     * 지도 미리보기 조회에 필요한 DB 작업만 짧은 읽기 트랜잭션으로 실행한다.
     *
     * <p>JDBC scalar row를 프록시 없이 불변 스냅샷으로 매핑하므로 트랜잭션이 종료된 뒤에도
     * Redis 혜택 조회와 응답 조립 과정에서 DB 커넥션을 점유하지 않는다.</p>
     */
    @Transactional(readOnly = true, timeout = 5)
    public List<StorePreviewProjection> findStorePreviewsInView(
            double minLat,
            double maxLat,
            double minLng,
            double maxLng,
            double centerLat,
            double centerLng,
            String category,
            int limit
    ) {
        return mapRows(storeRepository.findStorePreviewsInView(
                        minLat,
                        maxLat,
                        minLng,
                        maxLng,
                        centerLat,
                        centerLng,
                        category,
                        limit
                ));
    }

    @Transactional(readOnly = true, timeout = 5)
    public StorePreviewLookup findStorePreviewsInViewSingleQuery(
            double minLat, double maxLat, double minLng, double maxLng,
            double centerLat, double centerLng, String category, int limit
    ) {
        StorePreviewSingleQueryRepository.RawLookup rows = singleQueryRepository.findInView(
                minLat, maxLat, minLng, maxLng, centerLat, centerLng, category, limit);
        List<StorePreviewProjection> previews = mapRows(rows.stores());
        List<Long> partnerIds = previews.stream().map(StorePreviewProjection::getPartnerId).distinct().toList();
        return new StorePreviewLookup(previews,
                partnerBenefitCacheService.assembleDirectRows(partnerIds, rows.benefits()));
    }

    // The repository closes its read transaction before typed JSON decoding and response assembly.
    public StorePreviewLookup findStorePreviewsInViewWithSnapshots(
            double minLat, double maxLat, double minLng, double maxLng,
            double centerLat, double centerLng, String category, int limit) {
        var rows = singleQueryRepository.findInViewWithSnapshots(
                minLat, maxLat, minLng, maxLng, centerLat, centerLng, category, limit);
        return new StorePreviewLookup(mapRows(rows.stores()), snapshotStore.decode(rows.payloads()));
    }

    @Transactional(readOnly = true, timeout = 5)
    public StorePreviewLookup findStorePreviewsInViewWithBenefits(
            double minLat, double maxLat, double minLng, double maxLng,
            double centerLat, double centerLng, String category, int limit
    ) {
        List<StorePreviewProjection> previews = mapRows(storeRepository.findStorePreviewsInView(
                minLat, maxLat, minLng, maxLng, centerLat, centerLng, category, limit));
        return withBenefits(previews, previews.size());
    }

    @Transactional(readOnly = true, timeout = 5)
    public List<StorePreviewProjection> findStorePreviewPageInView(
            double minLat, double maxLat, double minLng, double maxLng, String category, long afterStoreId, int limit) {
        return mapRows(storeRepository.findStorePreviewPageInView(
                minLat, maxLat, minLng, maxLng, category, afterStoreId, limit));
    }

    @Transactional(readOnly = true, timeout = 5)
    public StorePreviewLookup findStorePreviewPageInViewWithBenefits(
            double minLat, double maxLat, double minLng, double maxLng,
            String category, long afterStoreId, int pageSize
    ) {
        List<StorePreviewProjection> previews = mapRows(storeRepository.findStorePreviewPageInView(
                minLat, maxLat, minLng, maxLng, category, afterStoreId, pageSize + 1));
        return withBenefits(previews, Math.max(0, pageSize));
    }

    @Transactional(readOnly = true, timeout = 5)
    public List<StorePreviewProjection> findNearbyStorePreviewPage(
            String category, double lat, double lng, double radiusMeters, long afterStoreId, int limit) {
        return mapRows(storeRepository.findNearbyStorePreviewPage(
                category, lat, lng, radiusMeters, afterStoreId, limit));
    }

    @Transactional(readOnly = true, timeout = 5)
    public StorePreviewLookup findNearbyStorePreviewPageWithBenefits(
            String category, double lat, double lng, double radiusMeters, long afterStoreId, int pageSize
    ) {
        List<StorePreviewProjection> previews = mapRows(storeRepository.findNearbyStorePreviewPage(
                category, lat, lng, radiusMeters, afterStoreId, pageSize + 1));
        return withBenefits(previews, Math.max(0, pageSize));
    }

    private StorePreviewLookup withBenefits(List<StorePreviewProjection> previews, int visibleLimit) {
        List<Long> partnerIds = previews.stream().limit(visibleLimit)
                .map(StorePreviewProjection::getPartnerId).filter(Objects::nonNull).distinct().toList();
        return new StorePreviewLookup(previews,
                partnerBenefitCacheService.getBenefitsBatchInCurrentReadOnlyTransaction(partnerIds));
    }

    public record StorePreviewLookup(
            List<StorePreviewProjection> previews,
            Map<Long, List<BenefitCacheDto>> benefitsByPartner
    ) {}

    private List<StorePreviewProjection> mapRows(List<Object[]> rows) {
        return rows.stream()
                .<StorePreviewProjection>map(StorePreviewSnapshot::from)
                .toList();
    }

    private record StorePreviewSnapshot(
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
    ) implements StorePreviewProjection {

        private static StorePreviewSnapshot from(Object[] row) {
            return new StorePreviewSnapshot(
                    ((Number) row[0]).longValue(),
                    ((Number) row[1]).longValue(),
                    (String) row[2],
                    (String) row[3],
                    (String) row[4],
                    (String) row[5],
                    (String) row[6],
                    ((Number) row[7]).doubleValue(),
                    ((Number) row[8]).doubleValue(),
                    (String) row[9],
                    (String) row[10],
                    (String) row[11],
                    (String) row[12],
                    (Boolean) row[13]
            );
        }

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
    }
}
