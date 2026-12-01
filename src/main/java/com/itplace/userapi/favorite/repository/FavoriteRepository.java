package com.itplace.userapi.favorite.repository;

import com.itplace.userapi.benefit.entity.Benefit;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import com.itplace.userapi.favorite.entity.Favorite;
import com.itplace.userapi.favorite.entity.FavoriteId;
import com.itplace.userapi.user.entity.User;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FavoriteRepository extends JpaRepository<Favorite, FavoriteId> {

    @Query(value = """
            SELECT p.partnerId, p.partnerName, p.image,
                   COALESCE(MIN(CASE WHEN COALESCE(b.active, true) = true AND EXISTS (
                       SELECT policy.benefitCarrierPolicyId FROM BenefitCarrierPolicy policy
                       WHERE policy.benefit = b AND COALESCE(policy.active, true) = true
                         AND (policy.publicationStatus IS NULL OR policy.publicationStatus = com.itplace.userapi.benefit.entity.enums.PublicationStatus.APPROVED)
                   ) THEN b.benefitId ELSE NULL END), MIN(b.benefitId))
            FROM Favorite f JOIN f.benefit b JOIN b.partner p
            WHERE f.user.id = :userId
              AND (:category = '' OR LOWER(p.category) = LOWER(:category))
              AND (:keyword = '' OR LOWER(p.partnerName) LIKE LOWER(CONCAT('%', :keyword, '%')))
            GROUP BY p.partnerId, p.partnerName, p.image
            ORDER BY CASE WHEN MAX(f.createdDate) IS NULL THEN 1 ELSE 0 END,
                     MAX(f.createdDate) DESC, LOWER(p.partnerName), p.partnerId
            """,
            countQuery = """
            SELECT COUNT(DISTINCT p.partnerId)
            FROM Favorite f JOIN f.benefit b JOIN b.partner p
            WHERE f.user.id = :userId
              AND (:category = '' OR LOWER(p.category) = LOWER(:category))
              AND (:keyword = '' OR LOWER(p.partnerName) LIKE LOWER(CONCAT('%', :keyword, '%')))
            """)
    Page<Object[]> findPartnerGroups(@Param("userId") Long userId,
                                     @Param("category") String category,
                                     @Param("keyword") String keyword,
                                     Pageable pageable);

    @Query("SELECT DISTINCT p.partnerId FROM Favorite f JOIN f.benefit b JOIN b.partner p "
            + "WHERE f.user.id = :userId AND p.partnerId IN :partnerIds")
    List<Long> findSavedPartnerIds(@Param("userId") Long userId, @Param("partnerIds") List<Long> partnerIds);

    @Query("""
            SELECT DISTINCT p.partnerId, policy.carrier
            FROM BenefitCarrierPolicy policy JOIN policy.benefit b JOIN b.partner p
            WHERE p.partnerId IN :partnerIds AND COALESCE(b.active, true) = true
              AND COALESCE(policy.active, true) = true
              AND (policy.publicationStatus IS NULL OR policy.publicationStatus = com.itplace.userapi.benefit.entity.enums.PublicationStatus.APPROVED)
            """)
    List<Object[]> findActivePublicCarriersByPartnerIds(@Param("partnerIds") List<Long> partnerIds);

    @Query("SELECT f FROM Favorite f JOIN FETCH f.benefit b WHERE f.user.id = :userId "
            + "AND b.partner.partnerId = :partnerId ORDER BY b.benefitId")
    List<Favorite> findByUserAndPartner(@Param("userId") Long userId, @Param("partnerId") Long partnerId);

    @Query(
            value = """
                    SELECT f FROM Favorite f
                    JOIN FETCH f.benefit b
                    LEFT JOIN FETCH b.partner
                    WHERE f.user = :user
                    """,
            countQuery = "SELECT COUNT(f) FROM Favorite f WHERE f.user = :user"
    )
    Page<Favorite> findPageByUserWithBenefitAndPartner(
            @Param("user") User user,
            Pageable pageable
    );

    @Query("""
                SELECT f FROM Favorite f
                JOIN FETCH f.benefit b
                JOIN FETCH b.partner
                WHERE f.user.id = :userId
                ORDER BY f.createdDate DESC
            """)
    List<Favorite> findByUserIdWithBenefitAndPartner(@Param("userId") Long userId);

    @Query("SELECT COUNT(f) > 0 FROM Favorite f WHERE f.user.id = :userId AND f.createdDate > :createdAfter")
    boolean existsByUserIdAndCreatedDateAfter(@Param("userId") Long userId,
                                              @Param("createdAfter") java.time.LocalDateTime createdAfter);

    @Query(
            value = """
                    SELECT f FROM Favorite f
                    JOIN FETCH f.benefit b
                    LEFT JOIN FETCH b.partner
                    WHERE f.user = :user
                      AND b.mainCategory = :mainCategory
                    """,
            countQuery = """
                    SELECT COUNT(f) FROM Favorite f
                    JOIN f.benefit b
                    WHERE f.user = :user
                      AND b.mainCategory = :mainCategory
                    """
    )
    Page<Favorite> findPageByUserAndCategoryWithBenefitAndPartner(
            @Param("user") User user,
            @Param("mainCategory") MainCategory mainCategory,
            Pageable pageable
    );

    @Query("""
                SELECT f FROM Favorite f
                JOIN FETCH f.benefit b
                LEFT JOIN FETCH b.partner
                WHERE f.user = :user
                  AND b.benefitName LIKE %:keyword%
            """)
    List<Favorite> findByUserAndBenefit_BenefitNameContaining(
            @Param("user") User user,
            @Param("keyword") String keyword
    );

    boolean existsByUserAndBenefit(User user, Benefit benefit);

    @Query("SELECT f.benefit.benefitId FROM Favorite f WHERE f.user.id = :userId AND f.benefit.benefitId IN :benefitIds")
    List<Long> findFavoriteBenefitIdsByUser(@Param("userId") Long userId, @Param("benefitIds") List<Long> benefitIds);


    @Query("SELECT f.benefit.benefitId, COUNT(f) FROM Favorite f WHERE f.benefit.benefitId IN :benefitIds GROUP BY f.benefit.benefitId")
    List<Object[]> countFavoritesByBenefitIds(@Param("benefitIds") List<Long> benefitIds);


    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM Favorite f WHERE f.user = :user AND f.benefit.benefitId IN :benefitIds ORDER BY f.benefit.benefitId")
    List<Favorite> findForRemoval(@Param("user") User user, @Param("benefitIds") List<Long> benefitIds);


    @Query("""
            SELECT f FROM Favorite f
            JOIN FETCH f.benefit b
            LEFT JOIN FETCH b.partner p
            WHERE f.user = :user
              AND b.benefitName LIKE %:keyword%
              AND p.category LIKE %:category%
            """)
    List<Favorite> searchByUserKeywordAndPartnerCategoryWithBenefitAndPartner(
            @Param("user") User user,
            @Param("keyword") String keyword,
            @Param("category") String category
    );

    boolean existsByUser_IdAndBenefit_BenefitId(Long userId, Long benefitId);

    void deleteByUser_Id(Long userId);
}
