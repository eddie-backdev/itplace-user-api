package com.itplace.userapi.map.service;

import com.itplace.userapi.map.entity.Store;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class StorePartnerBusinessPolicy {

    private static final Pattern NON_SEARCH_CHARACTER = Pattern.compile("[^가-힣a-z0-9]+");

    private static final Set<String> STORAGE_ONLY_PARTNERS = Set.of("미니창고다락");
    private static final String VERIFIED_DARAK_CAFE_ADDRESS = "인천중구신포로23번길104";

    private StorePartnerBusinessPolicy() {
    }

    public static boolean matches(Store store) {
        if (store == null || store.getPartner() == null) {
            return false;
        }
        String address = store.getRoadAddress() == null || store.getRoadAddress().isBlank()
                ? store.getAddress() : store.getRoadAddress();
        return matchesNormalizedPartner(normalize(store.getPartner().getPartnerName()), store.getStoreName(),
                store.getBusiness(), address);
    }

    public static boolean matches(String partnerName, String business) {
        return matches(partnerName, business, null);
    }

    public static boolean matches(String partnerName, String business, String roadAddress) {
        return matchesNormalizedPartner(normalize(partnerName), null, business, roadAddress);
    }

    public static boolean matches(String partnerName, String storeName, String business, String address) {
        return matchesNormalizedPartner(normalize(partnerName), storeName, business, address);
    }

    static boolean matchesNormalizedPartner(String normalizedPartnerName, String business) {
        return matchesNormalizedPartner(normalizedPartnerName, null, business, null);
    }

    static boolean matchesNormalizedPartner(String normalizedPartnerName, String business, String roadAddress) {
        return matchesNormalizedPartner(normalizedPartnerName, null, business, roadAddress);
    }

    static boolean matchesNormalizedPartner(String normalizedPartnerName, String storeName, String business,
                                            String address) {
        String normalizedAddress = normalize(address);
        if ("다락".equals(normalizedPartnerName)
                && (VERIFIED_DARAK_CAFE_ADDRESS.equals(normalizedAddress)
                || VERIFIED_DARAK_CAFE_ADDRESS.replaceFirst("^인천", "인천광역시").equals(normalizedAddress))
                && isCafeBusiness(normalize(business))) {
            return storeName != null && "다락".equals(normalize(storeName));
        }
        if ("다락".equals(normalizedPartnerName)) {
            return false;
        }
        if (!STORAGE_ONLY_PARTNERS.contains(normalizedPartnerName)) {
            return true;
        }
        String normalizedBusiness = normalize(business);
        if (!normalizedBusiness.contains("보관") && !normalizedBusiness.contains("저장")) return false;
        if (storeName == null) return false;
        String normalizedStoreName = normalize(storeName);
        boolean brandedStoreName = normalizedStoreName.startsWith("다락")
                || normalizedStoreName.startsWith("미니창고다락");
        boolean verifiedBranchName = normalizedStoreName.endsWith("점") || normalizedStoreName.endsWith("역")
                || normalizedBusiness.endsWith("다락");
        return brandedStoreName && verifiedBranchName;
    }

    private static boolean isCafeBusiness(String normalizedBusiness) {
        return normalizedBusiness.contains("카페")
                || normalizedBusiness.contains("커피숍")
                || normalizedBusiness.contains("커피전문점");
    }

    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return NON_SEARCH_CHARACTER.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
    }
}
