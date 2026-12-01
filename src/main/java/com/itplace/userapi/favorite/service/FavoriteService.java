package com.itplace.userapi.favorite.service;

import com.itplace.userapi.favorite.dto.response.FavoriteDetailResponse;
import com.itplace.userapi.favorite.dto.response.FavoriteResponse;
import com.itplace.userapi.favorite.dto.response.PartnerFavoriteResponse;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface FavoriteService {
    void addFavorite(Long userId, Long benefitId);

    void removeFavorites(Long userId, List<Long> benefitIds);

    Page<FavoriteResponse> getFavorites(Long userId, String category, Pageable pageable);

    List<FavoriteResponse> searchFavorites(Long userId, String keyword, String category);

    FavoriteDetailResponse getBenefitDetail(Long benefitId);

    Page<PartnerFavoriteResponse> getPartnerFavorites(Long userId, String category, String keyword, Pageable pageable);

    List<Long> getPartnerFavoriteStates(Long userId, List<Long> partnerIds);

    void addPartnerFavorite(Long userId, Long partnerId);

    void removePartnerFavorite(Long userId, Long partnerId);
}
