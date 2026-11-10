package com.itplace.userapi.benefit.repository;

import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import com.itplace.userapi.benefit.entity.enums.MembershipOptionType;
import com.itplace.userapi.benefit.entity.enums.UsageType;

/** Flat row produced by the direct batch query; nullable policy and tier fields come from LEFT JOINs. */
public interface PartnerBenefitDirectRow {
    Long getBenefitId();
    Boolean getBenefitActive();
    String getBenefitName();
    MainCategory getMainCategory();
    Long getPartnerId();
    String getPartnerName();
    Long getPolicyId();
    Boolean getPolicyActive();
    String getCarrierBenefitName();
    MembershipOptionType getMembershipOptionType();
    String getSourceOptionLabel();
    UsageType getUsageType();
    Long getTierId();
    Carrier getCarrier();
    Grade getGrade();
    String getContext();
}
