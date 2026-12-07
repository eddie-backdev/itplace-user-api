package com.itplace.userapi.map.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.itplace.userapi.map.entity.Store;
import com.itplace.userapi.partner.entity.Partner;
import org.junit.jupiter.api.Test;

class StorePartnerBusinessPolicyTest {

    @Test
    void verifiedDarakCafeAddressIsAcceptedButOtherNonStorageDarakRowsAreRejected() {
        Store cafe = Store.builder()
                .partner(Partner.builder().partnerName("다락").build())
                .storeName("다락")
                .business("카페")
                .roadAddress("인천 중구 신포로23번길 104")
                .build();
        Store cafeAddressFallback = Store.builder()
                .partner(Partner.builder().partnerName("다락").build())
                .storeName("다락")
                .business("음식점 > 카페 > 커피전문점")
                .address("인천광역시 중구 신포로23번길 104")
                .build();

        assertThat(StorePartnerBusinessPolicy.matches(cafe)).isTrue();
        assertThat(StorePartnerBusinessPolicy.matches(cafeAddressFallback)).isTrue();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "카페")).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "카페", "인천 중구 신포로23번길 105")).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "다락", "카페", "인천광역시 중구 신포로23번길 104")).isTrue();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "다락옆카페", "카페", "인천 중구 신포로23번길 104")).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "다락이삿짐보관", "보관", "인천 중구 신포로23번길 104")).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "다락", "창고", "인천 중구 신포로23번길 104")).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches("다락", "카페", null)).isFalse();
    }

    @Test
    void storageRowsStillRequireStorageBusinessAndCanonicalStoragePartnerNamePasses() {
        assertThat(StorePartnerBusinessPolicy.matches("다락", "물품 보관")).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches("미니창고 다락", "다락 상동역점", "보관 서비스", null)).isTrue();
        assertThat(StorePartnerBusinessPolicy.matches("미니창고 다락", "다락 독산현대지식산업센터",
                "서비스 산업 보관 저장 무인보관함 다락", null)).isTrue();
        assertThat(StorePartnerBusinessPolicy.matches("미니창고 다락", "다락 역삼", "보관 서비스", null)).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches(Store.builder()
                .partner(Partner.builder().partnerName("미니창고 다락").build())
                .storeName("다락 암사역점")
                .business("보관 서비스")
                .build())).isTrue();
        assertThat(StorePartnerBusinessPolicy.matches(Store.builder()
                .partner(Partner.builder().partnerName("미니창고 다락").build())
                .storeName("가구다락창고")
                .business("보관 서비스")
                .build())).isFalse();
        assertThat(StorePartnerBusinessPolicy.matches(Store.builder()
                .partner(Partner.builder().partnerName("미니창고 다락").build())
                .storeName("다락이삿짐보관")
                .business("보관 서비스")
                .build())).isFalse();
    }
}
