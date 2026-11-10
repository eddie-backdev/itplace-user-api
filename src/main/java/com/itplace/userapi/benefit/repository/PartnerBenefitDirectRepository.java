package com.itplace.userapi.benefit.repository;

import com.itplace.userapi.benefit.entity.Benefit;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Single-query source for the map's cache-bypass comparison path. */
public interface PartnerBenefitDirectRepository extends Repository<Benefit, Long> {
    @Query("""
            SELECT b.benefitId AS benefitId,
                   b.active AS benefitActive,
                   b.benefitName AS benefitName,
                   b.mainCategory AS mainCategory,
                   partner.partnerId AS partnerId,
                   partner.partnerName AS partnerName,
                   policy.benefitCarrierPolicyId AS policyId,
                   policy.active AS policyActive,
                   policy.carrierBenefitName AS carrierBenefitName,
                   policy.membershipOptionType AS membershipOptionType,
                   policy.sourceOptionLabel AS sourceOptionLabel,
                   policy.usageType AS usageType,
                   tier.carrierTierBenefitId AS tierId,
                   policy.carrier AS carrier,
                   tier.grade AS grade,
                   tier.context AS context
            FROM Benefit b
            JOIN b.partner partner
            LEFT JOIN b.carrierPolicies policy ON policy.active IS NULL OR policy.active <> false
            LEFT JOIN policy.tierBenefits tier
            WHERE partner.partnerId IN :partnerIds
              AND (b.active IS NULL OR b.active <> false)
            """)
    List<PartnerBenefitDirectRow> findRowsByPartnerIds(@Param("partnerIds") List<Long> partnerIds);
}
