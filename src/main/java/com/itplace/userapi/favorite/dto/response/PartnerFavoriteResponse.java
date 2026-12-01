package com.itplace.userapi.favorite.dto.response;

import com.itplace.userapi.benefit.dto.response.PartnerBenefitListResponse.BenefitPreview;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class PartnerFavoriteResponse {
    private Long partnerId;
    private String partnerName;
    private String partnerImage;
    private Long benefitId;
    private String benefitName;
    @Builder.Default
    private List<Carrier> carriers = List.of();
    @Builder.Default
    private List<BenefitPreview> previews = List.of();
}
