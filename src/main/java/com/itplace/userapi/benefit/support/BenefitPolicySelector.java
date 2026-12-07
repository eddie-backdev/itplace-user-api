package com.itplace.userapi.benefit.support;

import com.itplace.userapi.benefit.entity.BenefitCarrierPolicy;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.benefit.dto.ProgramWindow;
import com.itplace.userapi.benefit.dto.BenefitOffer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BenefitPolicySelector {
    private static final List<Carrier> ORDER = List.of(Carrier.SKT, Carrier.KT, Carrier.LGU);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Pattern EXPLICIT_PERIOD = Pattern.compile(
            "기간\\s*[:：]?\\s*(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})(?:\\([^)]*\\))?\\s*~\\s*"
                    + "(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})(?:\\([^)]*\\))?");
    private static final Pattern EXPLICIT_PERIOD_START = Pattern.compile(
            "기간\\s*[:：]?\\s*\\d{4}\\.\\d{1,2}\\.\\d{1,2}");

    private BenefitPolicySelector() {}

    public static List<BenefitCarrierPolicy> eligible(List<BenefitCarrierPolicy> policies,
                                                       List<Carrier> carriers, UsageType usageType) {
        List<Carrier> order = carriers == null || carriers.isEmpty() ? ORDER : carriers;
        Instant now = Instant.now();
        return policies.stream()
                .filter(policy -> !Boolean.FALSE.equals(policy.getActive()))
                .filter(policy -> isCurrentlyEligible(policy, now))
                .filter(policy -> carriers == null || carriers.isEmpty() || carriers.contains(policy.getCarrier()))
                .filter(policy -> usageType == null || policy.getUsageType() == usageType || policy.getUsageType() == UsageType.BOTH)
                .sorted(Comparator.comparingInt((BenefitCarrierPolicy policy) -> {
                    int index = policy.getCarrier() == null ? -1 : order.indexOf(policy.getCarrier());
                    return index < 0 ? order.size() : index;
                }).thenComparing(BenefitCarrierPolicy::getBenefitCarrierPolicyId, Comparator.nullsLast(Long::compareTo)))
                .toList();
    }

    public static boolean isCurrentlyEligible(BenefitCarrierPolicy policy, Instant now) {
        boolean datedCampaign = policy.getCarrier() == Carrier.SKT && policy.getSourceCategory() != null
                && (policy.getSourceCategory().equalsIgnoreCase("SKT_VIP_PICK")
                || policy.getSourceCategory().equalsIgnoreCase("SKT_T_DAY"));
        ProgramWindow window = policy.getConditions() == null ? null : policy.getConditions().programWindow();
        if (datedCampaign && window == null || window != null && window.endsAt() == null) return false;
        if (window != null && (window.startsAt() != null && now.isBefore(window.startsAt())
                || !now.isBefore(window.endsAt()))) return false;
        return !isOutsideKtEventWindow(policy, now);
    }

    public static boolean isExpiredKtEvent(BenefitCarrierPolicy policy, Instant now) {
        List<LocalDateRange> eventPeriods = ktEventPeriods(policy);
        if (eventPeriods == null) return false;
        LocalDate today = now.atZone(SEOUL).toLocalDate();
        return eventPeriods.stream().allMatch(period -> today.isAfter(period.end()));
    }

    public static Instant ktEventWindowEndExclusive(BenefitCarrierPolicy policy) {
        List<LocalDateRange> eventPeriods = ktEventPeriods(policy);
        if (eventPeriods == null) return null;
        return eventPeriods.stream().map(LocalDateRange::end).max(LocalDate::compareTo)
                .orElseThrow().plusDays(1).atStartOfDay(SEOUL).toInstant();
    }

    private static boolean isOutsideKtEventWindow(BenefitCarrierPolicy policy, Instant now) {
        List<LocalDateRange> eventPeriods = ktEventPeriods(policy);
        if (eventPeriods == null) return false;
        LocalDate today = now.atZone(SEOUL).toLocalDate();
        return eventPeriods.stream().allMatch(period -> today.isBefore(period.start()) || today.isAfter(period.end()));
    }

    private static List<LocalDateRange> ktEventPeriods(BenefitCarrierPolicy policy) {
        if (policy.getCarrier() != Carrier.KT || policy.getConditions() == null
                || policy.getConditions().offers().isEmpty()) return null;
        List<LocalDateRange> eventPeriods = policy.getConditions().offers().stream()
                .map(offer -> ktEventPeriod(policy, offer))
                .toList();
        // ponytail: only infer whole-policy expiry when every structured offer is a dated Dal.Dal event;
        // source reprocessing can add programWindow when broader campaign data is needed.
        return eventPeriods.stream().anyMatch(java.util.Objects::isNull) ? null : eventPeriods;
    }

    private static LocalDateRange ktEventPeriod(BenefitCarrierPolicy policy, BenefitOffer offer) {
        String eventText = normalize(policy.getSourceCategory()) + normalize(offer.title())
                + normalize(offer.sourceText());
        if (!eventText.contains("달달혜택")) return null;
        LinkedHashSet<LocalDateRange> periods = new LinkedHashSet<>();
        for (String line : offer.availability()) {
            if (!EXPLICIT_PERIOD_START.matcher(line).find()) continue;
            Matcher matcher = EXPLICIT_PERIOD.matcher(line);
            if (!matcher.find()) return null;
            do {
                try {
                    LocalDate start = LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                            Integer.parseInt(matcher.group(3)));
                    LocalDate end = LocalDate.of(Integer.parseInt(matcher.group(4)), Integer.parseInt(matcher.group(5)),
                            Integer.parseInt(matcher.group(6)));
                    if (end.isBefore(start)) return null;
                    periods.add(new LocalDateRange(start, end));
                } catch (java.time.DateTimeException | NumberFormatException invalidDate) {
                    return null;
                }
            } while (matcher.find());
            }
        return periods.size() == 1 ? periods.iterator().next() : null;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}·]", "");
    }

    private record LocalDateRange(LocalDate start, LocalDate end) {}
}
