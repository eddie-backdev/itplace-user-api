package com.itplace.userapi.benefit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.itplace.userapi.benefit.dto.BenefitConditions;
import com.itplace.userapi.benefit.dto.BenefitFact;
import com.itplace.userapi.benefit.dto.BenefitOffer;
import com.itplace.userapi.benefit.dto.OfferResolution;
import com.itplace.userapi.benefit.entity.BenefitCarrierPolicy;
import com.itplace.userapi.benefit.entity.CarrierTierBenefit;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.reference.ReferenceDataService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class BenefitPreviewSummaryBuilderTest {
    private final BenefitPreviewSummaryBuilder builder = new BenefitPreviewSummaryBuilder(
            new BenefitOfferMatcher(mock(ReferenceDataService.class)));

    @Test
    void buildsOneSummaryFromTheExplicitlyLinkedOfferAndKeepsTypedConditions() {
        BenefitOffer offer = new BenefitOffer("tuesday", "화요일 혜택", null, UsageType.OFFLINE,
                List.of("SKT_LITE"), true, List.of("신선식품"), List.of("매주 화요일"), List.of(), List.of(), List.of(), List.of(),
                null, List.of(
                new BenefitFact("DISCOUNT_RATE", new BigDecimal("10"), "PERCENT", null,
                        null, null, null, "MAX", "최대 10% 할인", null),
                new BenefitFact("MIN_SPEND", new BigDecimal("10000"), "KRW", null,
                        null, null, null, "MIN", "10,000원 이상 결제", null),
                new BenefitFact("USAGE_LIMIT", new BigDecimal("1"), "COUNT", "DAY", null, null,
                        "KT:VIP_CHOICE", "MAX", "VIP 초이스 연 1회", null)));
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.SINGLE, null);
        CarrierTierBenefit linked = tier("tuesday", Grade.SKT_LITE, "화요일 할인\n회원 초이스 한도");
        CarrierTierBenefit unlinked = tier(null, Grade.SKT_LITE, "다른 혜택과 공유하는 문맥");

        var summary = builder.build(conditions, List.of(linked, unlinked), Carrier.SKT, List.of(Grade.SKT_LITE));

        assertThat(summary).isNotNull();
        assertThat(summary.offerKey()).isEqualTo("tuesday");
        assertThat(summary.title()).isEqualTo("화요일 할인\n회원 초이스 한도");
        assertThat(summary.condition()).contains("신선식품", "매주 화요일", "10,000원 이상 결제");
        assertThat(summary.limit()).contains("VIP 초이스 연 1회");
        assertThat(summary.grades()).containsExactly("SKT_LITE");
        assertThat(summary.version()).isEqualTo("1");
        assertThat(summary.condition()).doesNotContain("다른 혜택");
    }

    @Test
    void omitsOperationalProductProseButKeepsConciseManufacturedDrinkScope() {
        BenefitOffer points = new BenefitOffer("points", "포인트 적립", null, UsageType.OFFLINE,
                List.of("SKT_SILVER"), false, List.of("적립된 포인트는 제휴포인트로 전환됩니다."),
                List.of("쿠폰은 현금으로 교환할 수 없습니다."), List.of(), List.of(), List.of(), List.of(),
                null, List.of(fact("REWARD_POINTS", "5", "EXACT")));
        BenefitConditions pointConditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(points), OfferResolution.SINGLE, null);

        var pointSummary = builder.build(pointConditions, List.of(), Carrier.SKT, List.of());

        assertThat(pointSummary.condition()).isEqualTo("대상 상품·이용 조건은 상세에서 확인");
        assertThat(pointSummary.title()).doesNotContain("전환");

        BenefitOffer gongcha = new BenefitOffer("gongcha", "공차 할인", null, UsageType.OFFLINE,
                List.of("SKT_SILVER"), false, List.of("제조 음료에 한함"), List.of(), List.of(), List.of(),
                List.of(), List.of(), null, List.of(fact("DISCOUNT_RATE", "10", "EXACT")));
        BenefitConditions drinkConditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(gongcha), OfferResolution.SINGLE, null);

        var drinkSummary = builder.build(drinkConditions, List.of(), Carrier.SKT, List.of());

        assertThat(drinkSummary.condition()).isEqualTo("제조 음료에 한함");
    }

    @Test
    void neverPromotesUnscopedRawLimitTextIntoTheCardSummary() {
        BenefitOffer offer = new BenefitOffer("silver", "다락 할인", null, UsageType.OFFLINE,
                List.of("SKT_SILVER"), false, List.of("다락 상품"), List.of(), List.of(),
                List.of("T멤버십 VIP 고객님 최초 1개월 무료"), List.of(), List.of());
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.SINGLE, null);

        var summary = builder.build(conditions, List.of(), Carrier.SKT, List.of());

        assertThat(summary).isNotNull();
        assertThat(summary.limit()).isEmpty();
    }

    @Test
    void doesNotPromoteTierOrProductConditionsToTheHeadlineWithoutARewardFact() {
        BenefitOffer offer = new BenefitOffer("membership", "상시혜택",
                "사이즈업 금액이 600원을 초과하는 경우, 600원 할인 후 차액을 결제하여 이용 가능", UsageType.OFFLINE,
                List.of("SKT_SILVER"), false, List.of("특정 메뉴 주문 시"), List.of("평일 한정"),
                List.of(), List.of(), List.of(), List.of(), null,
                List.of(fact("DISCOUNT_AMOUNT", "600", "EXACT")));
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.SINGLE, null);

        var summary = builder.build(conditions, List.of(tier("membership", Grade.SKT_SILVER,
                "음료 사이즈 업")), Carrier.SKT, List.of());

        assertThat(summary.title()).isEqualTo("음료 사이즈 업");
        assertThat(summary.condition()).contains("특정 메뉴 주문 시", "평일 한정");
    }

    @Test
    void generalGradePreviewDoesNotInheritVipClausesFromAnAllGradesOffer() {
        String general = "QED 직영아카데미 3만원 할인";
        String vip = "백야드 판교 숏게임 1시간 무료는 지점에 사전 예약 후 이용 가능합니다.";
        BenefitOffer academy = new BenefitOffer("qed-academy", "상시혜택", "VIP 30,000원 할인",
                UsageType.OFFLINE, List.of(), true, List.of(), List.of(vip), List.of(), List.of(), List.of(), List.of(),
                null, List.of(new BenefitFact("DISCOUNT_AMOUNT", new BigDecimal("30000"), "KRW", null,
                        null, null, null, "EXACT", "VIP 30,000원 할인", null),
                        new BenefitFact("MIN_SPEND", new BigDecimal("50000"), "KRW", null,
                                null, null, null, "MIN", "VIP 고객 5만원 이상 결제 시", null),
                        new BenefitFact("USAGE_LIMIT", BigDecimal.ONE, "COUNT", "DAY", null, null, null,
                                "MAX", "VIP 고객 1일 1회", null)));
        BenefitOffer backyard = new BenefitOffer("qed-backyard", "VIP/VVIP", vip, UsageType.OFFLINE,
                List.of("KT_VIP", "KT_VVIP"), false, List.of(), List.of(vip), List.of(), List.of(), List.of(), List.of());
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(academy, backyard), OfferResolution.SCOPED, null);

        var summary = builder.build(conditions, List.of(
                tier("qed-academy", Grade.KT_GENERAL, general),
                tier("qed-backyard", Grade.KT_VIP, vip)), Carrier.KT, List.of(Grade.KT_GENERAL));

        assertThat(summary.title()).isEqualTo(general);
        assertThat(summary.condition()).doesNotContain("VIP", "백야드", "50,000원");
        assertThat(summary.limit()).isEmpty();
    }

    @Test
    void selectsFirstExplicitOfferWhenMultipleOffersAreAssignedAcrossThePreview() {
        BenefitOffer one = offer("one");
        BenefitOffer two = offer("two");
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(one, two), OfferResolution.SCOPED, null);

        var summary = builder.build(conditions, List.of(tier("one", Grade.SKT_LITE, "A"),
                tier("two", Grade.SKT_LITE, "B")), Carrier.SKT, List.of());

        assertThat(summary).isNotNull();
        assertThat(summary.offerKey()).isEqualTo("one");
    }

    @Test
    void summarizesCapacityBasedRaffleFromOfferSourceBeforeDiscountContext() {
        String source = "전등급 : LTE데이터룰렛 100% 할인\n"
                + "매월 25일부터 말일까지만 응모 가능\n"
                + "데이터 용량별 당첨 확률은 상이하며, 100MB~1GB 데이터 혜택 제공";
        BenefitOffer offer = new BenefitOffer("roulette", "KT 멤버십", source, UsageType.UNKNOWN,
                List.of("KT_GENERAL"), true, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                null, List.of(fact("DISCOUNT_RATE", "100", "EXACT")));
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.PARTIAL, null);

        var summary = builder.build(conditions, List.of(tier("roulette", Grade.KT_GENERAL,
                "LTE데이터룰렛 100% 할인")), Carrier.KT, List.of());

        assertThat(summary.title()).isEqualTo("응모 후 당첨 시 100MB~1GB 데이터 제공");
    }

    @Test
    void keepsOrdinaryHundredPercentDiscountTierContextAsTheHeadline() {
        BenefitOffer offer = new BenefitOffer("discount", "멤버십 할인", "전등급 100% 할인",
                UsageType.UNKNOWN, List.of("KT_GENERAL"), true, List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), null, List.of(fact("DISCOUNT_RATE", "100", "EXACT")));
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.PARTIAL, null);

        var summary = builder.build(conditions, List.of(tier("discount", Grade.KT_GENERAL, "100% 할인")),
                Carrier.KT, List.of());

        assertThat(summary.title()).isEqualTo("100% 할인");
    }

    @Test
    void doesNotConnectDistantRaffleInstructionsToUnrelatedDataCapacity() {
        BenefitOffer offer = capacityOffer("룰렛 응모 가능\n다른 혜택 안내\n유의사항\n100MB~1GB 데이터 제공");
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.PARTIAL, null);

        var summary = builder.build(conditions, List.of(tier("roulette", Grade.KT_GENERAL, "데이터 100% 할인")),
                Carrier.KT, List.of());

        assertThat(summary.title()).isEqualTo("데이터 100% 할인");
    }

    @Test
    void doesNotInventAnApplicationConditionWhenOnlyWinEvidenceIsPresent() {
        BenefitOffer offer = capacityOffer("추첨으로 당첨된 데이터 용량은 100MB~1GB 데이터 제공");
        BenefitConditions conditions = new BenefitConditions(List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(offer), OfferResolution.PARTIAL, null);

        var summary = builder.build(conditions, List.of(tier("roulette", Grade.KT_GENERAL, "데이터 100% 할인")),
                Carrier.KT, List.of());

        assertThat(summary.title()).isEqualTo("당첨 시 100MB~1GB 데이터 제공");
    }

    private static BenefitOffer capacityOffer(String source) {
        return new BenefitOffer("roulette", "멤버십", source, UsageType.UNKNOWN, List.of("KT_GENERAL"), true,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null,
                List.of(fact("DISCOUNT_RATE", "100", "EXACT")));
    }

    private static BenefitOffer offer(String key) {
        return new BenefitOffer(key, key, null, UsageType.BOTH, List.of("SKT_LITE"), true,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private static BenefitFact fact(String type, String value, String qualifier) {
        return fact(type, value, qualifier, null, null);
    }

    private static BenefitFact fact(String type, String value, String qualifier, String period, String sharedGroup) {
        return new BenefitFact(type, new BigDecimal(value), null, period, null, null, sharedGroup, qualifier, null, null);
    }

    private static CarrierTierBenefit tier(String key, Grade grade, String context) {
        BenefitCarrierPolicy policy = mock(BenefitCarrierPolicy.class);
        return CarrierTierBenefit.builder().benefitCarrierPolicy(policy).offerKey(key).grade(grade).context(context).build();
    }
}
