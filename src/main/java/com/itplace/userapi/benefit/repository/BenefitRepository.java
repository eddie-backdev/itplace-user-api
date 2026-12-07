package com.itplace.userapi.benefit.repository;

import com.itplace.userapi.benefit.entity.Benefit;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BenefitRepository extends JpaRepository<Benefit, Long> {
    @Query("""
                SELECT b FROM Benefit b
                JOIN FETCH b.partner p
                WHERE b.benefitId = :benefitId
                  AND COALESCE(b.active, true) = true
            """)
    Optional<Benefit> findDetailById(@Param("benefitId") Long benefitId);

    @Query("""
                SELECT b
                FROM Benefit b
                JOIN FETCH b.partner p
                WHERE p.partnerId IN :partnerIds
                  AND b.canonicalKey IN :canonicalKeys
            """)
    List<Benefit> findAllByPartnerIdsAndCanonicalKeys(
            @Param("partnerIds") List<Long> partnerIds,
            @Param("canonicalKeys") List<String> canonicalKeys
    );

    @Query("SELECT b FROM Benefit b JOIN FETCH b.partner WHERE b.partner.partnerId IN :partnerIds")
    List<Benefit> findAllByPartnerIdsWithPartner(@Param("partnerIds") List<Long> partnerIds);

    @Query("""
            SELECT DISTINCT b FROM Benefit b JOIN FETCH b.partner p
            WHERE p.partnerId = :partnerId AND COALESCE(b.active, true) = true
              AND EXISTS (SELECT policy.benefitCarrierPolicyId FROM BenefitCarrierPolicy policy
                          WHERE policy.benefit = b AND COALESCE(policy.active, true) = true
                            AND (policy.publicationStatus IS NULL OR policy.publicationStatus = com.itplace.userapi.benefit.entity.enums.PublicationStatus.APPROVED))
            ORDER BY b.benefitId
            """)
    List<Benefit> findFavoriteEligibleBenefitsByPartnerId(@Param("partnerId") Long partnerId);

    @Query("SELECT b FROM Benefit b JOIN FETCH b.partner WHERE b.benefitId IN :benefitIds")
    List<Benefit> findAllByIdWithPartner(@Param("benefitIds") List<Long> benefitIds);

    @Query("""
                SELECT DISTINCT b
                FROM Benefit b
                JOIN FETCH b.partner p
                JOIN b.carrierPolicies bcp
                WHERE p.partnerId IN :partnerIds
                  AND (:mainCategory IS NULL OR b.mainCategory = :mainCategory)
                  AND (:category IS NULL OR p.category = :category)
                  AND (:filter IS NULL OR bcp.usageType = :filter OR bcp.usageType = com.itplace.userapi.benefit.entity.enums.UsageType.BOTH)
                  AND bcp.carrier IN :carriers
                  AND COALESCE(b.active, true) = true
                  AND COALESCE(bcp.active, true) = true
            """)
    List<Benefit> findActiveBenefitsByPartnerIdsWithPartner(
            @Param("partnerIds") List<Long> partnerIds,
            @Param("mainCategory") MainCategory mainCategory,
            @Param("category") String category,
            @Param("filter") com.itplace.userapi.benefit.entity.enums.UsageType filter,
            @Param("carriers") List<com.itplace.userapi.benefit.entity.enums.Carrier> carriers
    );

    @Query(
            value = """
                SELECT b.* FROM benefit b
                LEFT JOIN partner p ON p.partnerId = b.partnerId
                LEFT JOIN benefitCarrierPolicy bcp ON bcp.benefitId = b.benefitId
                WHERE (:mainCategory IS NULL OR b.mainCategory = :mainCategory)
                  AND (:category IS NULL OR p.category = :category)
                  AND (:filter IS NULL OR
                       (:filter = 'ONLINE' AND bcp.usageType IN ('online', 'both')) OR
                       (:filter = 'OFFLINE' AND bcp.usageType IN ('offline', 'both')))
                  AND (:keyword IS NULL OR (
                       LOWER(b.benefitName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(p.partnerName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(COALESCE(p.category, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(COALESCE(bcp.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(COALESCE(bcp.manual, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       EXISTS (
                           SELECT 1 FROM carrierTierBenefit ctb
                           WHERE ctb.benefitCarrierPolicyId = bcp.benefitCarrierPolicyId
                             AND LOWER(ctb.context) LIKE LOWER(CONCAT('%', :keyword, '%'))
                       )
                  ))
                  AND (:carrierFilterEnabled = false OR bcp.carrier IN (:carriers))
                  AND COALESCE(b.active, true) = true
                  AND COALESCE(bcp.active, true) = true
                  AND (bcp.kt_event_valid_through IS NULL OR
                       bcp.kt_event_valid_through >= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::DATE)
                GROUP BY b.benefitId
                ORDER BY
                  CASE WHEN :sort = 'NAME_ASC' THEN LOWER(b.benefitName) END ASC,
                  CASE WHEN :sort = 'NAME_DESC' THEN LOWER(b.benefitName) END DESC,
                  CASE WHEN :sort = 'LATEST' THEN b.benefitId END DESC,
                  (SELECT COUNT(*) FROM favorite f WHERE f.benefitId = b.benefitId) DESC,
                  b.benefitId ASC
            """,
            countQuery = """
                SELECT COUNT(DISTINCT b.benefitId) FROM benefit b
                LEFT JOIN partner p ON p.partnerId = b.partnerId
                LEFT JOIN benefitCarrierPolicy bcp ON bcp.benefitId = b.benefitId
                WHERE (:mainCategory IS NULL OR b.mainCategory = :mainCategory)
                  AND (:category IS NULL OR p.category = :category)
                  AND (:filter IS NULL OR
                       (:filter = 'ONLINE' AND bcp.usageType IN ('online', 'both')) OR
                       (:filter = 'OFFLINE' AND bcp.usageType IN ('offline', 'both')))
                  AND (:keyword IS NULL OR (
                       LOWER(b.benefitName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(p.partnerName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(COALESCE(p.category, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(COALESCE(bcp.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       LOWER(COALESCE(bcp.manual, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                       EXISTS (
                           SELECT 1 FROM carrierTierBenefit ctb
                           WHERE ctb.benefitCarrierPolicyId = bcp.benefitCarrierPolicyId
                             AND LOWER(ctb.context) LIKE LOWER(CONCAT('%', :keyword, '%'))
                       )
                  ))
                  AND (:carrierFilterEnabled = false OR bcp.carrier IN (:carriers))
                  AND COALESCE(b.active, true) = true
                  AND COALESCE(bcp.active, true) = true
                  AND (bcp.kt_event_valid_through IS NULL OR
                       bcp.kt_event_valid_through >= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::DATE)
            """,
            nativeQuery = true
    )
    Page<Benefit> findFilteredBenefits(
            @Param("mainCategory") String mainCategory,
            @Param("category") String category,
            @Param("filter") String filter,
            @Param("keyword") String keyword,
            @Param("carrierFilterEnabled") boolean carrierFilterEnabled,
            @Param("carriers") List<String> carriers,
            @Param("sort") String sort,
            Pageable pageable
    );

    @Query("""
                SELECT b
                FROM Benefit b
                JOIN FETCH b.partner p
                WHERE b.benefitId = :benefitId
                  AND COALESCE(b.active, true) = true
            """)
    Optional<Benefit> findBenefitWithPartnerById(@Param("benefitId") Long benefitId);

    //ElasticSearch Indexer 사용
    @Query("""
                SELECT b FROM Benefit b
                JOIN FETCH b.partner
            """)
    List<Benefit> findAllWithPartnerAndTierBenefits();

    @Query("""
                SELECT DISTINCT b
                FROM Benefit b
                JOIN FETCH b.partner p
                WHERE b.partner.partnerId = :partnerId
                  AND (:mainCategory IS NULL OR b.mainCategory = :mainCategory)
                  AND COALESCE(b.active, true) = true
            """)
    List<Benefit> findMapBenefitsWithPartnerAndTierBenefits(
            @Param("partnerId") Long partnerId,
            @Param("mainCategory") MainCategory mainCategory
    );
}
