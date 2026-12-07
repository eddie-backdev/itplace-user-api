package com.itplace.userapi.benefit.support;

import static org.assertj.core.api.Assertions.assertThat;
import com.itplace.userapi.benefit.entity.BenefitCarrierPolicy;
import com.itplace.userapi.benefit.dto.BenefitOffer;
import com.itplace.userapi.benefit.dto.BenefitConditions;
import com.itplace.userapi.benefit.dto.ProgramWindow;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import java.util.List;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class BenefitPolicySelectorTest {
    @Test
    void selectsActiveRequestedCarrierAndUsageWithDeterministicOrder() {
        var inactive = policy(1L, Carrier.SKT, false, UsageType.BOTH);
        var online = policy(2L, Carrier.KT, true, UsageType.ONLINE);
        var both = policy(3L, Carrier.KT, null, UsageType.BOTH);
        var offline = policy(4L, Carrier.LGU, true, UsageType.OFFLINE);
        var policies = List.of(offline, both, inactive, online);
        assertThat(BenefitPolicySelector.eligible(policies, List.of(), null)).containsExactly(online, both, offline);
        assertThat(BenefitPolicySelector.eligible(policies, List.of(Carrier.KT), UsageType.OFFLINE)).containsExactly(both);
        assertThat(BenefitPolicySelector.eligible(policies, List.of(Carrier.SKT), null)).isEmpty();
        assertThat(BenefitPolicySelector.eligible(policies, List.of(Carrier.LGU, Carrier.KT), UsageType.OFFLINE)).containsExactly(offline, both);
    }

    @Test
    void excludesUnavailableProgramWindowsFromLegacyBenefitSurfaces() {
        Instant now = Instant.now();
        var active = policy(10L, Carrier.SKT, true, UsageType.BOTH);
        active.setSourceCategory("SKT_VIP_PICK");
        active.setConditions(new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), null, null, List.of(), List.of(), new ProgramWindow(now.minusSeconds(1), now.plusSeconds(60))));
        var upcoming = policy(11L, Carrier.SKT, true, UsageType.BOTH);
        upcoming.setSourceCategory("SKT_T_DAY");
        upcoming.setConditions(new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), null, null, List.of(), List.of(), new ProgramWindow(now.plusSeconds(60), now.plusSeconds(600))));
        var expired = policy(12L, Carrier.SKT, true, UsageType.BOTH);
        expired.setSourceCategory("SKT_VIP_PICK");
        expired.setConditions(new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), null, null, List.of(), List.of(), new ProgramWindow(now.minusSeconds(600), now)));

        assertThat(BenefitPolicySelector.eligible(List.of(active, upcoming, expired), List.of(), null))
                .containsExactly(active);
    }

    @Test
    void excludesOnlyExplicitlyDatedKtEventsAndKeepsPermanentBenefitsWithDatedCoupons() {
        Instant now = Instant.parse("2026-12-07T03:00:00Z");
        String expiredPeriod = "기간 : 2026.11.02(월) ~ 2026.11.30(월)";
        var expiredEvent = policy(20L, Carrier.KT, true, UsageType.OFFLINE);
        expiredEvent.setSourceCategory("달.달.혜택");
        expiredEvent.setConditions(new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new BenefitOffer("offer", "맥도날드 KT 멤버십",
                        "[맥도날드 KT 멤버십]\n[달.달.혜택] 기간별 이벤트", UsageType.BOTH, List.of(), true,
                        List.of(), List.of("▶ 대상 : KT 멤버십 전등급\n- " + expiredPeriod,
                                "▶ 대상 : KT 멤버십 전등급\n※ 이벤트 기간 중 다른 제휴사로 달.달.혜택을 이미 사용한 경우, 중복 이용 불가"),
                        List.of(), List.of(), List.of(), List.of())), null, null));
        var permanentWithCoupon = policy(21L, Carrier.KT, true, UsageType.BOTH);
        permanentWithCoupon.setConditions(new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new BenefitOffer("coupon", "상시 멤버십 혜택",
                        "상시 할인과 기간 한정 쿠폰 제공", UsageType.BOTH, List.of(), true, List.of(),
                        List.of(expiredPeriod), List.of(), List.of(), List.of(), List.of())), null, null));
        var eventWithMultiplePeriods = policy(22L, Carrier.KT, true, UsageType.BOTH);
        eventWithMultiplePeriods.setConditions(new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new BenefitOffer("split-event", "KT 멤버십",
                        "[달.달.혜택] 회차별 혜택", UsageType.BOTH, List.of(), true, List.of(),
                        List.of(expiredPeriod, "기간 : 2026.12.01(화) ~ 2026.12.31(목)"),
                        List.of(), List.of(), List.of(), List.of())), null, null));

        assertThat(BenefitPolicySelector.isCurrentlyEligible(expiredEvent, now)).isFalse();
        assertThat(BenefitPolicySelector.isCurrentlyEligible(permanentWithCoupon, now)).isTrue();
        assertThat(BenefitPolicySelector.isCurrentlyEligible(eventWithMultiplePeriods, now)).isTrue();
        assertThat(BenefitPolicySelector.isCurrentlyEligible(expiredEvent,
                Instant.parse("2026-11-30T14:59:59Z"))).isTrue();
    }

    private BenefitCarrierPolicy policy(Long id, Carrier carrier, Boolean active, UsageType usage) {
        return BenefitCarrierPolicy.builder().benefitCarrierPolicyId(id).carrier(carrier).active(active).usageType(usage).build();
    }
}
