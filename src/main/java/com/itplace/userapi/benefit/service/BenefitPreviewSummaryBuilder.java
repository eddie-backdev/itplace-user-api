package com.itplace.userapi.benefit.service;

import com.itplace.userapi.benefit.dto.BenefitConditions;
import com.itplace.userapi.benefit.dto.BenefitFact;
import com.itplace.userapi.benefit.dto.BenefitOffer;
import com.itplace.userapi.benefit.dto.OfferResolution;
import com.itplace.userapi.benefit.dto.response.PartnerBenefitListResponse.BenefitPreviewSummary;
import com.itplace.userapi.benefit.entity.CarrierTierBenefit;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

@Component
public class BenefitPreviewSummaryBuilder {
    private static final Pattern DATA_CAPACITY_RANGE = Pattern.compile(
            "(?i)(\\d+(?:\\.\\d+)?\\s*(?:MB|GB)\\s*[~〜–-]\\s*\\d+(?:\\.\\d+)?\\s*(?:MB|GB))");
    private final BenefitOfferMatcher matcher;
    public BenefitPreviewSummaryBuilder(BenefitOfferMatcher matcher) {
        this.matcher = matcher;
    }

    public BenefitPreviewSummary build(BenefitConditions conditions, List<CarrierTierBenefit> tiers,
                                       Carrier carrier, List<Grade> requestedGrades) {
        return build(conditions, tiers, carrier, requestedGrades, null);
    }

    public BenefitPreviewSummary build(BenefitConditions conditions, List<CarrierTierBenefit> tiers,
                                       Carrier carrier, List<Grade> requestedGrades, UsageType channel) {
        if (conditions == null || conditions.offerResolution() == OfferResolution.UNRESOLVED
                || !matcher.hasKnownOffers(conditions)) return null;
        List<BenefitOffer> eligible = matcher.scope(conditions, channel, carrier, requestedGrades).offers();
        if (eligible.isEmpty()) return null;

        Set<String> assignedKeys = tiers.stream().filter(t -> t.getOfferKey() != null && !t.getOfferKey().isBlank())
                .filter(t -> requestedGrades.isEmpty() || requestedGrades.contains(t.getGrade()))
                .map(CarrierTierBenefit::getOfferKey).collect(java.util.stream.Collectors.toSet());
        BenefitOffer offer;
        if (!assignedKeys.isEmpty()) {
            List<BenefitOffer> linked = eligible.stream().filter(o -> assignedKeys.contains(o.key())).toList();
            if (linked.isEmpty()) return null;
            offer = requestedGrades.stream().flatMap(grade -> linked.stream()
                    .filter(candidate -> tiers.stream().anyMatch(tier -> grade.equals(tier.getGrade())
                            && candidate.key().equals(tier.getOfferKey())))).findFirst().orElse(linked.get(0));
        } else {
            offer = eligible.get(0);
        }
        if (offer.key() == null || offer.key().isBlank()) return null;

        List<CarrierTierBenefit> linkedTiers = tiers.stream().filter(t -> offer.key().equals(t.getOfferKey()))
                .filter(t -> requestedGrades.isEmpty() || requestedGrades.contains(t.getGrade())).toList();
        boolean ambiguousTierContext = tiers.stream().filter(t -> offer.key().equals(t.getOfferKey()))
                .map(CarrierTierBenefit::getContext).filter(java.util.Objects::nonNull)
                .map(String::trim).filter(s -> !s.isBlank()).distinct().count() > 1;
        boolean ambiguousSummaryScope = ambiguousTierContext
                || conditions.offers().size() > 1 && Boolean.TRUE.equals(offer.allGrades());
        List<String> grades = offer.gradeCodes();
        boolean allGrades = Boolean.TRUE.equals(offer.allGrades());
        if (!linkedTiers.isEmpty() && grades.isEmpty() && !allGrades) {
            grades = linkedTiers.stream().map(CarrierTierBenefit::getGrade).filter(java.util.Objects::nonNull)
                    .map(Grade::getCode).distinct().toList();
        }
        List<BenefitFact> facts = offer.facts();
        List<String> linkedContexts = linkedTiers.stream().map(CarrierTierBenefit::getContext)
                .filter(java.util.Objects::nonNull).map(String::trim).filter(s -> !s.isBlank()).distinct().toList();
        String linkedContext = linkedContexts.size() == 1 ? linkedContexts.get(0) : "";
        List<String> productScopes = (ambiguousSummaryScope ? List.<String>of() : offer.products()).stream()
                .map(BenefitPreviewSummaryBuilder::brief)
                .filter(BenefitPreviewSummaryBuilder::isCompactScope).toList();
        List<String> availabilityScopes = (ambiguousSummaryScope ? List.<String>of() : offer.availability()).stream()
                .map(BenefitPreviewSummaryBuilder::brief)
                .filter(BenefitPreviewSummaryBuilder::isCompactScope).toList();
        boolean omittedSourceScope = !offer.products().isEmpty() && productScopes.isEmpty()
                || !offer.availability().isEmpty() && availabilityScopes.isEmpty();
        String product = productScopes.stream().findFirst().orElse("");
        String availability = availabilityScopes.stream().findFirst().orElse("");
        boolean genericTitle = offer.title() == null || offer.title().isBlank()
                || offer.title().matches("(?i)(할인형|적립형|혜택|포인트 사용)(?:\\s*[—-].*)?");
        // Headline only source text scoped to this offer; never synthesize one from parsed facts or conditions.
        String eventDataTitle = ambiguousSummaryScope ? null : eventDataTitle(offer.sourceText());
        String title = firstText(eventDataTitle, linkedContext, ambiguousSummaryScope ? null : offer.sourceText(),
                genericTitle ? null : offer.title(), "혜택 상세 보기");
        List<String> linkedNotes = linkedContext.lines().skip(1).map(String::trim).filter(s -> !s.isBlank()).toList();
        List<String> minSpend = sourceClauses(ambiguousSummaryScope ? List.of() : facts.stream()
                .filter(f -> "MIN_SPEND".equals(f.type())).toList());
        List<String> details = Stream.of(product, availability).filter(s -> !s.isBlank())
                .filter(s -> !s.contains(title) && !title.contains(s))
                .distinct()
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        details.addAll(linkedNotes.stream().map(BenefitPreviewSummaryBuilder::brief).filter(BenefitPreviewSummaryBuilder::isCompactScope)
                .filter(s -> !s.equals(title)).toList());
        String condition = boundedConditions(minSpend, details, omittedSourceScope);
        List<String> typedLimits = sourceClauses(ambiguousSummaryScope ? List.of() : facts.stream()
                .filter(f -> Set.of("USAGE_LIMIT", "SPEND_CAP", "DISCOUNT_CAP").contains(f.type())).toList());
        String limit = join(typedLimits);
        // Untagged tier text is never joined to a parsed offer: only explicitly linked rows can refine grades.
        return new BenefitPreviewSummary(offer.key(), title, bounded(condition, 100), bounded(limit, 80),
                offer.usageType() == null ? UsageType.UNKNOWN : offer.usageType(), grades, allGrades, "1");
    }

    private static List<String> sourceClauses(List<BenefitFact> facts) {
        return facts.stream().map(BenefitFact::sourceText).filter(s -> s != null && !s.isBlank())
                .map(String::trim).distinct().toList();
    }

    private static String firstText(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return "혜택 상세 보기";
    }

    private static String eventDataTitle(String sourceText) {
        if (sourceText == null) return null;
        String[] lines = sourceText.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            Matcher capacity = DATA_CAPACITY_RANGE.matcher(lines[i]);
            if (!capacity.find()) continue;
            int start = Math.max(0, i - 1);
            int end = Math.min(lines.length, i + 2);
            String evidence = String.join(" ", java.util.Arrays.copyOfRange(lines, start, end));
            if (!evidence.contains("데이터") || !(evidence.contains("당첨") || evidence.contains("추첨"))) continue;
            String range = capacity.group(1).replaceAll("\\s+", "");
            String prefix = evidence.contains("응모") ? "응모 후 " : "";
            return prefix + "당첨 시 " + range + " 데이터 제공";
        }
        return null;
    }

    private static String join(List<String> values) {
        return values.stream().filter(v -> v != null && !v.isBlank()).map(String::trim).distinct()
                .collect(java.util.stream.Collectors.joining(" · "));
    }

    private static boolean isCompactScope(String value) {
        if (value == null || value.isBlank()) return false;
        String text = value.trim();
        return text.length() <= 60 && !text.matches(".*(?:습니다|됩니다|불가합니다|바랍니다|하세요|있습니다)[.!。]?");
    }

    private static String boundedConditions(List<String> required, List<String> details, boolean omittedSourceScope) {
        List<String> kept = new java.util.ArrayList<>(required);
        List<String> uniqueDetails = details.stream().distinct().toList();
        for (String detail : uniqueDetails) {
            List<String> candidate = new java.util.ArrayList<>(kept);
            candidate.add(detail);
            if (join(candidate).length() <= 100) kept.add(detail);
        }
        if (omittedSourceScope || uniqueDetails.size() > kept.size() - required.size()) {
            String note = "대상 상품·이용 조건은 상세에서 확인";
            if (join(Stream.concat(kept.stream(), Stream.of(note)).toList()).length() <= 100) kept.add(note);
        }
        return bounded(join(kept), 100);
    }

    private static String brief(String value) {
        if (value == null || value.isBlank()) return "";
        String clean = value.trim();
        return clean.length() <= 60 ? clean : "";
    }

    private static String bounded(String value, int maxLength) {
        if (value == null || value.isBlank()) return "";
        String clean = value.trim();
        return clean.length() <= maxLength ? clean : "";
    }
}
