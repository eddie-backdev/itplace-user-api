package com.itplace.userapi.favorite.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

class FavoriteRepositoryQueryContractTest {

    @Test
    void favoritePageQueriesFetchBenefitAndPartnerWithoutPerRowLazyLoads() {
        assertFetchesBenefitAndPartner("findPageByUserWithBenefitAndPartner");
        assertFetchesBenefitAndPartner("findPageByUserAndCategoryWithBenefitAndPartner");
    }

    @Test
    void categorySearchFetchesBenefitAndPartnerWithoutPerRowLazyLoads() {
        assertFetchesBenefitAndPartner("searchByUserKeywordAndPartnerCategoryWithBenefitAndPartner");
    }

    @Test
    void partnerFavoritePageGroupsBeforePagingAndHasDistinctCount() {
        Query query = repositoryMethod("findPartnerGroups").getAnnotation(Query.class);

        assertThat(query.value()).containsIgnoringCase("GROUP BY p.partnerId")
                .containsIgnoringCase("MAX(f.createdDate) DESC")
                .containsIgnoringCase("LOWER(p.partnerName)")
                .containsIgnoringCase("COALESCE(policy.active, true)");
        assertThat(query.countQuery()).containsIgnoringCase("COUNT(DISTINCT p.partnerId)");
    }

    private void assertFetchesBenefitAndPartner(String methodName) {
        Query query = repositoryMethod(methodName).getAnnotation(Query.class);

        assertThat(query).isNotNull();
        assertThat(query.value())
                .containsIgnoringCase("JOIN FETCH f.benefit")
                .containsIgnoringCase("JOIN FETCH b.partner");
    }

    private Method repositoryMethod(String methodName) {
        return Arrays.stream(FavoriteRepository.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
    }
}
