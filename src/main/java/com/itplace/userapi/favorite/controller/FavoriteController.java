package com.itplace.userapi.favorite.controller;

import com.itplace.userapi.common.ApiResponse;
import com.itplace.userapi.favorite.dto.response.FavoriteDetailResponse;
import com.itplace.userapi.favorite.dto.request.FavoriteRequest;
import com.itplace.userapi.favorite.dto.response.FavoriteResponse;
import com.itplace.userapi.favorite.dto.response.PartnerFavoriteResponse;
import com.itplace.userapi.common.PageResult;
import com.itplace.userapi.favorite.dto.request.RemoveFavoritesRequest;
import com.itplace.userapi.favorite.FavoriteCode;
import com.itplace.userapi.favorite.service.FavoriteService;
import com.itplace.userapi.security.auth.common.PrincipalDetails;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@io.swagger.v3.oas.annotations.tags.Tag(name = "Favorites", description = "즐겨찾기 관련 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    // 즐겨찾기 등록
    @PostMapping
    public ResponseEntity<ApiResponse<Void>> addFavorite(
            @AuthenticationPrincipal PrincipalDetails principalDetails,
            @RequestBody FavoriteRequest request) {
        favoriteService.addFavorite(principalDetails.getUserId(), request.getBenefitId());
        ApiResponse<Void> body = ApiResponse.ok(FavoriteCode.FAVORITE_ADD_SUCCESS);
        return body.toResponseEntity();
    }

    // 즐겨찾기 삭제
    @DeleteMapping
    public ResponseEntity<ApiResponse<Void>> removeFavorite(
            @AuthenticationPrincipal PrincipalDetails principalDetails,
            @Valid @RequestBody RemoveFavoritesRequest request) {
        favoriteService.removeFavorites(principalDetails.getUserId(), request.getBenefitIds());
        ApiResponse<Void> body = ApiResponse.ok(FavoriteCode.FAVORITE_DELETE_SUCCESS);
        return body.toResponseEntity();
    }

    // 즐겨찾기 목록 조회 (페이징, 필터링)
    @GetMapping
    public ResponseEntity<ApiResponse<PageResult<FavoriteResponse>>> getFavorites(
            @AuthenticationPrincipal PrincipalDetails principalDetails,
            @RequestParam(required = false) String category,
            @PageableDefault(page = 0, size = 6) Pageable pageable) {
        Long userId = principalDetails.getUserId();
        Page<FavoriteResponse> page = favoriteService.getFavorites(userId, category, pageable);
        PageResult<FavoriteResponse> result = PageResult.of(page);
        ApiResponse<PageResult<FavoriteResponse>> body = ApiResponse.of(FavoriteCode.FAVORITE_BENEFIT_SUCCESS, result);
        return body.toResponseEntity();
    }

    @GetMapping("/partners")
    public ResponseEntity<ApiResponse<PageResult<PartnerFavoriteResponse>>> getPartnerFavorites(
            @AuthenticationPrincipal PrincipalDetails principalDetails,
            @RequestParam(required = false) String category,
            @RequestParam(required = false, defaultValue = "") String keyword,
            @PageableDefault(page = 0, size = 6) Pageable pageable) {
        PageResult<PartnerFavoriteResponse> result = PageResult.of(favoriteService.getPartnerFavorites(
                principalDetails.getUserId(), category, keyword, pageable));
        return ApiResponse.of(FavoriteCode.FAVORITE_BENEFIT_SUCCESS, result).toResponseEntity();
    }

    @GetMapping("/partners/states")
    public ResponseEntity<ApiResponse<List<Long>>> getPartnerFavoriteStates(
            @AuthenticationPrincipal PrincipalDetails principalDetails,
            @RequestParam(required = false) List<Long> partnerIds) {
        List<Long> result = favoriteService.getPartnerFavoriteStates(principalDetails.getUserId(), partnerIds);
        return ApiResponse.of(FavoriteCode.FAVORITE_BENEFIT_SUCCESS, result).toResponseEntity();
    }

    @PutMapping("/partners/{partnerId}")
    public ResponseEntity<ApiResponse<Void>> addPartnerFavorite(
            @AuthenticationPrincipal PrincipalDetails principalDetails, @PathVariable Long partnerId) {
        favoriteService.addPartnerFavorite(principalDetails.getUserId(), partnerId);
        return ApiResponse.<Void>ok(FavoriteCode.FAVORITE_ADD_SUCCESS).toResponseEntity();
    }

    @DeleteMapping("/partners/{partnerId}")
    public ResponseEntity<ApiResponse<Void>> removePartnerFavorite(
            @AuthenticationPrincipal PrincipalDetails principalDetails, @PathVariable Long partnerId) {
        favoriteService.removePartnerFavorite(principalDetails.getUserId(), partnerId);
        return ApiResponse.<Void>ok(FavoriteCode.FAVORITE_DELETE_SUCCESS).toResponseEntity();
    }

    // 즐겨찾기 혜택 이름 검색
    @GetMapping("/search")
    public ResponseEntity<ApiResponse<List<FavoriteResponse>>> searchFavorites(
            @AuthenticationPrincipal PrincipalDetails principalDetails,
            @RequestParam(required = false, defaultValue = "") String keyword,
            @RequestParam(required = false, defaultValue = "전체") String category) {
        List<FavoriteResponse> favorites = favoriteService.searchFavorites(principalDetails.getUserId(), keyword, category);
        ApiResponse<List<FavoriteResponse>> body = ApiResponse.of(FavoriteCode.FAVORITE_BENEFIT_SEARCH_SUCCESS,
                favorites);
        return body.toResponseEntity();
    }


    // 즐겨찾기 혜택 상세
    @GetMapping("/benefits/{benefitId}")
    public ResponseEntity<ApiResponse<FavoriteDetailResponse>> getBenefitDetail(
            @PathVariable Long benefitId) {
        FavoriteDetailResponse detail = favoriteService.getBenefitDetail(benefitId);
        ApiResponse<FavoriteDetailResponse> body = ApiResponse.of(FavoriteCode.FAVORITE_BENEFIT_DETAIL_SUCCESS, detail);
        return body.toResponseEntity();
    }
}
