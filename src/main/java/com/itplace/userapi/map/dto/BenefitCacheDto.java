package com.itplace.userapi.map.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import com.itplace.userapi.benefit.entity.enums.MembershipOptionType;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.map.dto.response.TierBenefitDto;
import java.util.List;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class BenefitCacheDto {
    private Long benefitId;
    private String benefitName;
    private String displayName;
    private MembershipOptionType membershipOptionType;
    private String sourceOptionLabel;
    private UsageType usageType;
    private MainCategory mainCategory;
    private List<TierBenefitDto> tierBenefits;
    @JsonIgnore
    private Instant cacheExpiresAt;

    public BenefitCacheDto(Long benefitId, String benefitName, List<TierBenefitDto> tierBenefits) {
        this(benefitId, benefitName, null, null, tierBenefits);
    }

    public BenefitCacheDto(
            Long benefitId,
            String benefitName,
            UsageType usageType,
            MainCategory mainCategory,
            List<TierBenefitDto> tierBenefits
    ) {
        this(benefitId, benefitName, benefitName, null, null, usageType, mainCategory, tierBenefits);
    }

    public BenefitCacheDto(
            Long benefitId,
            String benefitName,
            String displayName,
            MembershipOptionType membershipOptionType,
            String sourceOptionLabel,
            UsageType usageType,
            MainCategory mainCategory,
            List<TierBenefitDto> tierBenefits
    ) {
        this(benefitId, benefitName, displayName, membershipOptionType, sourceOptionLabel,
                usageType, mainCategory, tierBenefits, null);
    }

    public BenefitCacheDto(
            Long benefitId,
            String benefitName,
            String displayName,
            MembershipOptionType membershipOptionType,
            String sourceOptionLabel,
            UsageType usageType,
            MainCategory mainCategory,
            List<TierBenefitDto> tierBenefits,
            Instant cacheExpiresAt
    ) {
        this.benefitId = benefitId;
        this.benefitName = benefitName;
        this.displayName = displayName;
        this.membershipOptionType = membershipOptionType;
        this.sourceOptionLabel = sourceOptionLabel;
        this.usageType = usageType;
        this.mainCategory = mainCategory;
        this.tierBenefits = tierBenefits;
        this.cacheExpiresAt = cacheExpiresAt;
    }

    public boolean isOfflineAvailable() {
        return usageType == UsageType.OFFLINE || usageType == UsageType.BOTH;
    }
}
