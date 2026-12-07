package com.itplace.userapi.benefit.dto.response;

import com.itplace.userapi.benefit.dto.BenefitConditions;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.benefit.entity.enums.MembershipOptionType;
import java.util.List;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PartnerBenefitDetailResponse {
    private Long partnerId;
    private String partnerName;
    private String category;
    private String image;
    private boolean hasStores;
    private List<CarrierBenefitGroup> carrierGroups;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CarrierBenefitGroup {
        private Carrier carrier;
        private List<CarrierBenefit> benefits;
        private List<CarrierProgram> programs;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CarrierProgram {
        private String code;
        private String label;
        private ProgramStatus status;
        private List<CarrierProgramItem> items;
    }

    public enum ProgramStatus { UPCOMING, ACTIVE }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CarrierProgramItem {
        private Long benefitId;
        private List<String> offerKeys;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DisplayRow {
        private String offerKey;
        private List<String> gradeCodes;
        private boolean allGrades;
        private String text;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CarrierBenefit {
        private Long benefitId;
        private String benefitName;
        private String displayName;
        private MembershipOptionType membershipOptionType;
        private String sourceOptionLabel;
        private String sourceBenefitName;
        private String description;
        private String benefitLimit;
        private String manual;
        private String url;
        private String sourceUrl;
        private Instant sourceCapturedAt;
        private BenefitConditions conditions;
        private UsageType usageType;
        private List<TierBenefitInfo> tierBenefits;
        private List<DisplayRow> displayRows;
        private Boolean isFavorite;
        private Long favoriteCount;
    }
}
