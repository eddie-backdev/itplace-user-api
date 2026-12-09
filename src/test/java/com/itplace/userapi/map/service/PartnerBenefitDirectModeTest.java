package com.itplace.userapi.map.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import com.itplace.userapi.benefit.entity.enums.MembershipOptionType;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.benefit.repository.BenefitCarrierPolicyRepository;
import com.itplace.userapi.benefit.repository.BenefitRepository;
import com.itplace.userapi.benefit.repository.CarrierTierBenefitRepository;
import com.itplace.userapi.benefit.repository.PartnerBenefitDirectRepository;
import com.itplace.userapi.benefit.repository.PartnerBenefitDirectRow;
import com.itplace.userapi.map.dto.BenefitCacheDto;
import com.itplace.userapi.map.dto.response.TierBenefitDto;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class PartnerBenefitDirectModeTest {
    @Test
    void queryModesUseSameTierOrderAndFirstVisibleContextWithoutMutatingCachedList() {
        TierBenefitDto skt = tier(Carrier.SKT, Grade.VIP, "SKT 첫 혜택");
        TierBenefitDto kt = tier(Carrier.KT, Grade.VIP, "KT 다음 혜택");
        List<TierBenefitDto> cached = new java.util.ArrayList<>(List.of(skt, kt));
        List<TierBenefitDto> singleQuery = List.of(kt, skt);

        List<TierBenefitDto> cachedResponse = PartnerBenefitCacheService.orderedTierBenefits(cached);
        List<TierBenefitDto> singleQueryResponse = PartnerBenefitCacheService.orderedTierBenefits(singleQuery);

        assertThat(cachedResponse).usingRecursiveComparison().isEqualTo(singleQueryResponse);
        assertThat(firstVisibleContext(cachedResponse)).isEqualTo(firstVisibleContext(singleQueryResponse))
                .isEqualTo("SKT 첫 혜택");
        assertThat(cached).containsExactly(skt, kt);
    }

    @Test
    void oneQueryKeepsEmptyBenefitsAndAppliesActiveAndTierRules() {
        var rows = List.of(
                row(1L, 10L, true, null, null, null, null, null, null, null, null, null, null),
                row(2L, 10L, true, 20L, null, "Cafe 할인형", MembershipOptionType.DISCOUNT, "할인", UsageType.ONLINE,
                        null, null, null, null),
                row(2L, 10L, true, 20L, null, "Cafe 할인형", MembershipOptionType.DISCOUNT, "할인", UsageType.ONLINE,
                        200L, Carrier.SKT, Grade.VIP, "온라인 전용"),
                row(3L, 10L, true, 30L, false, "제외 혜택", MembershipOptionType.UNKNOWN, null, UsageType.OFFLINE,
                        300L, Carrier.KT, Grade.VIP, "제외"),
                row(4L, 10L, false, 40L, true, "비활성 혜택", MembershipOptionType.UNKNOWN, null, UsageType.BOTH,
                        null, null, null, null)
        );
        var direct = mock(PartnerBenefitDirectRepository.class);
        when(direct.findRowsByPartnerIds(List.of(10L, 11L))).thenReturn(rows);
        var transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var service = new PartnerBenefitCacheService(mock(BenefitRepository.class),
                mock(BenefitCarrierPolicyRepository.class), mock(CarrierTierBenefitRepository.class),
                null, null, null, transactionManager, direct);
        ReflectionTestUtils.setField(service, "benefitsSource", "direct");

        Map<Long, List<BenefitCacheDto>> result = service.getBenefitsBatch(List.of(10L, 10L, 11L));

        assertThat(result.get(10L)).hasSize(3);
        assertThat(result.get(11L)).isEmpty();
        assertThat(result.get(10L)).extracting(BenefitCacheDto::getBenefitId)
                .containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(result.get(10L).stream().filter(dto -> dto.getBenefitId().equals(3L)).findFirst().orElseThrow()
                .getTierBenefits()).isEmpty();
        BenefitCacheDto cafe = result.get(10L).stream()
                .filter(dto -> dto.getBenefitId().equals(2L)).findFirst().orElseThrow();
        assertThat(cafe.getBenefitName()).isEqualTo("Cafe 멤버십 혜택 · 할인형");
        assertThat(cafe.getDisplayName()).isEqualTo("Cafe 멤버십 혜택");
        assertThat(cafe.getUsageType()).isEqualTo(UsageType.ONLINE);
        assertThat(cafe.getTierBenefits()).hasSize(1);
        assertThat(cafe.getTierBenefits().get(0).getCarrier()).isEqualTo(Carrier.SKT);
        verify(direct).findRowsByPartnerIds(List.of(10L, 11L));
        ArgumentCaptor<TransactionDefinition> transaction = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(transaction.capture());
        assertThat(transaction.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThat(transaction.getValue().getTimeout()).isEqualTo(5);
        assertThat(transaction.getValue().isReadOnly()).isFalse();
    }

    @Test
    void directModeDoesNotReadRedisOrCallThreeQueryLoader() {
        var direct = mock(PartnerBenefitDirectRepository.class);
        when(direct.findRowsByPartnerIds(List.of(10L))).thenReturn(List.of());
        var benefitRepository = mock(BenefitRepository.class);
        var service = new PartnerBenefitCacheService(benefitRepository, mock(BenefitCarrierPolicyRepository.class),
                mock(CarrierTierBenefitRepository.class), null, null, null,
                mock(PlatformTransactionManager.class), direct);
        ReflectionTestUtils.setField(service, "benefitsSource", "direct");

        service.getBenefitsBatch(List.of(10L));

        verify(benefitRepository, never()).findAllByPartnerIdsWithPartner(any());
    }

    @Test
    void nullActivesMultiplePoliciesAndTiersKeepLegacyUsageAndTierSemantics() {
        var rows = List.of(
                row(6L, 10L, null, 60L, null, "Alpha", MembershipOptionType.UNKNOWN, null,
                        null, 600L, Carrier.SKT, Grade.SKT_GOLD, "온라인: 예약 / 오프라인: 현장"),
                row(6L, 10L, null, 60L, null, "Alpha", MembershipOptionType.UNKNOWN, null,
                        UsageType.ONLINE, 601L, Carrier.SKT, Grade.VIP, "오프라인: 현장"),
                row(6L, 10L, null, 61L, true, "Beta", MembershipOptionType.UNKNOWN, null,
                        UsageType.BOTH, 610L, Carrier.KT, Grade.VIP, "공통")
        );
        var direct = mock(PartnerBenefitDirectRepository.class);
        when(direct.findRowsByPartnerIds(List.of(10L))).thenReturn(rows);
        var transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var service = new PartnerBenefitCacheService(mock(BenefitRepository.class),
                mock(BenefitCarrierPolicyRepository.class), mock(CarrierTierBenefitRepository.class),
                null, null, null, transactionManager, direct);
        ReflectionTestUtils.setField(service, "benefitsSource", "direct");

        BenefitCacheDto dto = service.getBenefitsBatch(List.of(10L)).get(10L).get(0);

        assertThat(dto.getUsageType()).isEqualTo(UsageType.BOTH);
        assertThat(dto.getBenefitName()).isEqualTo("Alpha");
        assertThat(dto.getTierBenefits()).extracting(tier -> tier.getContext())
                .containsExactly("온라인: 예약 / 오프라인: 현장", "오프라인: 현장", "공통");
        assertThat(dto.getTierBenefits().get(0).getOnlineContext()).isEqualTo("예약");
        assertThat(dto.getTierBenefits().get(0).getOfflineContext()).isEqualTo("현장");
    }

    private static PartnerBenefitDirectRow row(
            Long benefitId, Long partnerId, Boolean benefitActive, Long policyId, Boolean policyActive,
            String carrierBenefitName, MembershipOptionType option, String sourceOption, UsageType usage,
            Long tierId, Carrier carrier, Grade grade, String context
    ) {
        PartnerBenefitDirectRow row = mock(PartnerBenefitDirectRow.class);
        when(row.getBenefitId()).thenReturn(benefitId);
        when(row.getPartnerId()).thenReturn(partnerId);
        when(row.getBenefitActive()).thenReturn(benefitActive);
        when(row.getBenefitName()).thenReturn("혜택 " + benefitId);
        when(row.getMainCategory()).thenReturn(MainCategory.BASIC_BENEFIT);
        when(row.getPartnerName()).thenReturn("Cafe");
        when(row.getPolicyId()).thenReturn(policyId);
        when(row.getPolicyActive()).thenReturn(policyActive);
        when(row.getCarrierBenefitName()).thenReturn(carrierBenefitName);
        when(row.getMembershipOptionType()).thenReturn(option);
        when(row.getSourceOptionLabel()).thenReturn(sourceOption);
        when(row.getUsageType()).thenReturn(usage);
        when(row.getTierId()).thenReturn(tierId);
        when(row.getCarrier()).thenReturn(carrier);
        when(row.getGrade()).thenReturn(grade);
        when(row.getContext()).thenReturn(context);
        return row;
    }

    private static TierBenefitDto tier(Carrier carrier, Grade grade, String context) {
        return TierBenefitDto.builder().benefitId(10L).carrier(carrier).grade(grade).context(context).build();
    }

    private static String firstVisibleContext(List<TierBenefitDto> tiers) {
        return tiers.stream().map(TierBenefitDto::getContext).filter(context -> context != null && !context.isBlank())
                .findFirst().orElse("사용 가능한 혜택을 확인해 보세요.");
    }
}
