package com.itplace.userapi.benefit.service;

import com.itplace.userapi.benefit.dto.BenefitConditions;
import com.itplace.userapi.benefit.dto.BenefitFact;
import com.itplace.userapi.benefit.dto.BenefitOffer;
import com.itplace.userapi.benefit.dto.OfferResolution;
import com.itplace.userapi.benefit.dto.response.PartnerBenefitDetailResponse.DisplayRow;
import com.itplace.userapi.benefit.dto.response.TierBenefitInfo;
import com.itplace.userapi.benefit.entity.enums.Grade;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Strictly maps only grade-threshold rows whose source facts and tier scope agree. */
final class CarrierBenefitDisplayRows {
    private static final Pattern THRESHOLD = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*%[^\\n]*?(\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*(만원|만\\s*원|원)\\s*이상");
    private static final Pattern PERCENT = Pattern.compile("\\d+(?:\\.\\d+)?\\s*%");
    private static final Pattern GRADE_HEADER = Pattern.compile(
            "^\\s*(VVIP|VIP|우수)(?:\\s*등급)?(\\s*이상)?\\s*[:：]?\\s*\\d+(?:\\.\\d+)?\\s*%");

    private CarrierBenefitDisplayRows() {}

    static List<DisplayRow> complete(BenefitConditions conditions, List<TierBenefitInfo> tiers) {
        if (conditions == null || (conditions.offerResolution() != OfferResolution.SINGLE
                && conditions.offerResolution() != OfferResolution.SCOPED) || conditions.offers().isEmpty()
                || !conditions.normalizationIssues().isEmpty()) return null;
        if (conditions.offers().stream().map(BenefitOffer::key).filter(Objects::nonNull).distinct().count()
                != conditions.offers().size()) return null;
        Set<String> offerKeys = conditions.offers().stream().map(BenefitOffer::key).collect(Collectors.toSet());
        if (tiers.stream().anyMatch(tier -> tier.getOfferKey() == null || !offerKeys.contains(tier.getOfferKey()))) return null;
        List<DisplayRow> rows = new ArrayList<>();
        for (BenefitOffer offer : conditions.offers()) {
            if (offer.key() == null || offer.key().isBlank()) return null;
            List<TierBenefitInfo> keyedTiers = tiers.stream().filter(tier -> offer.key().equals(tier.getOfferKey())).toList();
            List<DisplayRow> offerRows = thresholdRows(offer, keyedTiers);
            if (offerRows == null || offerRows.isEmpty()) return null;
            rows.addAll(offerRows);
        }
        return rows.isEmpty() ? null : List.copyOf(rows);
    }

    static List<DisplayRow> scope(List<DisplayRow> completeRows, List<TierBenefitInfo> selectedTiers,
                                  BenefitConditions selectedConditions) {
        if (completeRows == null || selectedConditions == null || selectedConditions.offers().isEmpty()) return null;
        Set<String> selectedOffers = selectedConditions.offers().stream().map(BenefitOffer::key)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> selectedGrades = selectedTiers.stream().map(TierBenefitInfo::getGrade)
                .filter(Objects::nonNull).map(Grade::name).collect(Collectors.toSet());
        List<DisplayRow> scoped = completeRows.stream().filter(row -> selectedOffers.contains(row.getOfferKey()))
                .map(row -> DisplayRow.builder().offerKey(row.getOfferKey())
                        .gradeCodes(row.getGradeCodes().stream().filter(selectedGrades::contains).toList())
                        .allGrades(row.isAllGrades()).text(row.getText()).build())
                .filter(row -> row.isAllGrades() || !row.getGradeCodes().isEmpty()).toList();
        return scoped.isEmpty() ? null : scoped;
    }

    private static List<DisplayRow> thresholdRows(BenefitOffer offer, List<TierBenefitInfo> tiers) {
        if (tiers.isEmpty()) return null;
        Map<String, List<Threshold>> byGrade = new LinkedHashMap<>();
        for (TierBenefitInfo tier : tiers) {
            if (tier.getGrade() == null) return null;
            String context = String.join("\n", java.util.stream.Stream.of(
                    tier.getContext(), tier.getOnlineContext(), tier.getOfflineContext()).filter(Objects::nonNull).toList());
            if (context.lines().map(String::trim).filter(line -> !line.isBlank())
                    .anyMatch(line -> !THRESHOLD.matcher(line).find())) return null;
            Matcher matcher = THRESHOLD.matcher(context);
            List<Threshold> found = new ArrayList<>();
            while (matcher.find()) {
                BigDecimal rate = new BigDecimal(matcher.group(1));
                BigDecimal amount = new BigDecimal(matcher.group(2).replace(",", ""))
                        .multiply(matcher.group(3).contains("만") ? BigDecimal.valueOf(10_000) : BigDecimal.ONE);
                found.add(new Threshold(rate, amount));
            }
            if (PERCENT.matcher(context).results().count() != found.size()) return null;
            if (new LinkedHashSet<>(found).size() != found.size()) return null;
            if (!found.isEmpty()) byGrade.computeIfAbsent(tier.getGrade().name(), ignored -> new ArrayList<>()).addAll(found);
        }
        if (byGrade.isEmpty()) return null;

        Map<String, List<BenefitFact>> factsBySource = offer.facts().stream()
                .filter(fact -> fact.sourceText() != null && !fact.sourceText().isBlank())
                .collect(Collectors.groupingBy(BenefitFact::sourceText, LinkedHashMap::new, Collectors.toList()));
        Map<Threshold, List<FactCandidate>> candidates = new LinkedHashMap<>();
        for (var entry : factsBySource.entrySet()) {
            List<BenefitFact> rates = entry.getValue().stream().filter(fact -> "DISCOUNT_RATE".equals(fact.type())
                    && fact.value() != null && "PERCENT".equals(fact.unit())).toList();
            List<BenefitFact> minimums = entry.getValue().stream().filter(fact -> "MIN_SPEND".equals(fact.type())
                    && fact.value() != null && "KRW".equals(fact.unit())).toList();
            List<BenefitFact> caps = entry.getValue().stream().filter(fact -> "DISCOUNT_AMOUNT".equals(fact.type())
                    && "MAX".equals(fact.qualifier())).toList();
            if (rates.isEmpty() && minimums.isEmpty() && caps.isEmpty()) continue;
            if (rates.size() != 1 || minimums.size() != 1 || caps.size() > 1
                    || !GRADE_HEADER.matcher(entry.getKey()).find()) return null;
            Threshold key = new Threshold(rates.get(0).value(), minimums.get(0).value());
            candidates.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new FactCandidate(entry.getKey(), !caps.isEmpty()));
        }
        Set<Threshold> expected = byGrade.values().stream().flatMap(List::stream)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!candidates.keySet().equals(expected)) return null;

        List<DisplayRow> rows = new ArrayList<>();
        for (Threshold key : expected) {
            List<FactCandidate> matching = candidates.get(key);
            if (matching.stream().map(candidate -> normalizedBase(candidate.sourceText)).distinct().count() != 1) return null;
            int bestScore = matching.stream().mapToInt(candidate -> candidate.hasCap ? 1 : 0).max().orElse(0);
            List<FactCandidate> best = matching.stream().filter(candidate -> (candidate.hasCap ? 1 : 0) == bestScore).toList();
            if (best.size() != 1) return null;
            String source = best.get(0).sourceText;
            List<TierBenefitInfo> scopedTiers = tiers.stream()
                    .filter(tier -> byGrade.getOrDefault(tier.getGrade().name(), List.of()).contains(key)).toList();
            if (scopedTiers.stream().anyMatch(tier -> !applies(source, tier.getGrade().name()))) return null;
            List<String> grades = scopedTiers.stream().map(tier -> tier.getGrade().name()).distinct().toList();
            if (grades.isEmpty()) return null;
            rows.add(DisplayRow.builder().offerKey(offer.key()).gradeCodes(grades).allGrades(false).text(source).build());
        }
        return rows;
    }

    private static String normalizedBase(String source) {
        return source.replaceAll("[,，]?\\s*최대\\s*[\\d,.]+\\s*(?:만원|만\\s*원|원)\\s*할인", "")
                .replaceAll("[\\s:：.,()]", "");
    }

    private static boolean applies(String source, String grade) {
        Matcher header = GRADE_HEADER.matcher(source);
        if (!header.find()) return false;
        String target = header.group(1);
        boolean inclusive = header.group(2) != null && !header.group(2).isBlank();
        return switch (grade) {
            case "VVIP" -> target.equals("VVIP") || inclusive && (target.equals("VIP") || target.equals("우수"));
            case "VIP" -> target.equals("VIP") || inclusive && target.equals("우수");
            case "BASIC" -> target.equals("우수") || target.equals("BASIC");
            default -> false;
        };
    }

    private record Threshold(BigDecimal rate, BigDecimal amount) {
        private Threshold { rate = rate.stripTrailingZeros(); amount = amount.stripTrailingZeros(); }
    }
    private record FactCandidate(String sourceText, boolean hasCap) {}
}
