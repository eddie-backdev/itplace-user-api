package com.itplace.userapi.benefit.service;

import com.itplace.userapi.benefit.dto.BenefitConditions;
import com.itplace.userapi.benefit.dto.BenefitOffer;
import com.itplace.userapi.benefit.dto.ProgramWindow;
import com.itplace.userapi.benefit.dto.response.PartnerBenefitDetailResponse.CarrierProgram;
import com.itplace.userapi.benefit.dto.response.PartnerBenefitDetailResponse.CarrierProgramItem;
import com.itplace.userapi.benefit.dto.response.PartnerBenefitDetailResponse.ProgramStatus;
import com.itplace.userapi.benefit.entity.Benefit;
import com.itplace.userapi.benefit.entity.BenefitCarrierPolicy;
import com.itplace.userapi.benefit.entity.enums.Carrier;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Projects carrier-specific source records and structured offers into public detail programs. */
final class CarrierProgramProjector {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Pattern EXPLICIT_OFFER_PERIOD = Pattern.compile(
            "기간\\s*[:：]?\\s*(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})[\\s\\S]{0,20}?~[\\s\\S]{0,20}?(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})");
    private final Map<Carrier, Map<String, ProgramAccumulator>> programsByCarrier = new EnumMap<>(Carrier.class);

    public void addPrograms(BenefitCarrierPolicy policy, Benefit benefit,
                             BenefitConditions scopedConditions, Instant now) {
        Carrier carrier = policy.getCarrier();
        List<BenefitOffer> offers = scopedConditions == null ? List.of() : scopedConditions.offers();
        if (isCampaignCategory(policy)) {
            ProgramWindow window = campaignWindow(policy, now).orElse(null);
            if (window != null) addProgram(programsByCarrier, carrier,
                    policy.getSourceCategory().equalsIgnoreCase("SKT_VIP_PICK") ? "SKT_VIP_PICK" : "SKT_T_DAY",
                    policy.getSourceCategory().equalsIgnoreCase("SKT_VIP_PICK") ? "VIP PICK" : "T day",
                    benefit.getBenefitId(), List.of(), status(window, now));
            return;
        }

        if (carrier == Carrier.SKT) {
            List<BenefitOffer> picked = offers.stream()
                    .filter(offer -> isVipPick(offer.title())
                            || isTDay(offer.title()) && campaignWindow(policy, now).isPresent())
                    .toList();
            picked.forEach(offer -> addProgram(programsByCarrier, carrier,
                    isVipPick(offer.title()) ? "SKT_VIP_PICK" : "SKT_T_DAY",
                    isVipPick(offer.title()) ? "VIP PICK" : "T day", benefit.getBenefitId(),
                    keysFor(offer), offerStatus(offer, policy, now)));
            List<BenefitOffer> basic = offers.stream().filter(offer -> !picked.contains(offer)).toList();
            if (!offers.isEmpty() && !basic.isEmpty()) addProgram(programsByCarrier, carrier, "SKT_BASIC", "기본 혜택",
                    benefit.getBenefitId(), basic.size() == offers.size() ? List.of()
                            : basic.stream().map(BenefitOffer::key).filter(key -> key != null && !key.isBlank()).toList(),
                    ProgramStatus.ACTIVE);
            else if (offers.isEmpty()) addProgram(programsByCarrier, carrier, "SKT_BASIC", "기본 혜택",
                    benefit.getBenefitId(), List.of(), ProgramStatus.ACTIVE);
            return;
        }

        if (carrier == Carrier.KT) {
            String sourceCategory = normalizeProgramText(policy.getSourceCategory());
            String sourceIdentity = normalizeProgramText(policy.getSourceKey());
            if (offers.isEmpty()) {
                String categoryText = sourceCategory + sourceIdentity;
                String code = categoryText.contains("달달혜택") ? "KT_DALDAL"
                        : categoryText.contains("생일") ? "KT_BIRTHDAY"
                        : categoryText.contains("초이스") ? "KT_CHOICE_" + stableCode("초이스")
                        : categoryText.contains("상시") ? "KT_REGULAR" : "KT_BASIC";
                String label = code.equals("KT_DALDAL") ? "달달혜택"
                        : code.equals("KT_BIRTHDAY") ? "생일혜택"
                        : code.startsWith("KT_CHOICE") ? "초이스"
                        : code.equals("KT_REGULAR") ? "상시 혜택" : "기본 혜택";
                ProgramWindow window = policy.getConditions() == null ? null : policy.getConditions().programWindow();
                addProgram(programsByCarrier, carrier, code, label, benefit.getBenefitId(), List.of(),
                        window == null ? ProgramStatus.ACTIVE : status(window, now));
                return;
            }
            boolean hasRegularSection = sourceCategory.contains("상시") || offers.stream()
                    .map(BenefitOffer::title).filter(java.util.Objects::nonNull)
                    .map(this::normalizeProgramText).anyMatch(title -> title.contains("상시"));
            for (BenefitOffer offer : offers) {
                String title = firstNonBlank(offer.title(), policy.getSourceCategory());
                String normalized = normalizeProgramText(title + " " + policy.getSourceCategory() + " " + policy.getSourceKey());
                List<String> keys = keysFor(offer);
                if (normalized.contains("달달혜택")) addProgram(programsByCarrier, carrier, "KT_DALDAL", "달달혜택",
                        benefit.getBenefitId(), keys, offerStatus(offer, policy, now));
                else if (normalized.contains("상시")) addProgram(programsByCarrier, carrier, "KT_REGULAR", "상시 혜택",
                        benefit.getBenefitId(), keys, offerStatus(offer, policy, now));
                else if (normalized.contains("생일")) addProgram(programsByCarrier, carrier, "KT_BIRTHDAY", "생일혜택",
                        benefit.getBenefitId(), keys, offerStatus(offer, policy, now));
                else if (normalized.contains("초이스")) {
                    String choice = choiceLabel(title);
                    addProgram(programsByCarrier, carrier, "KT_CHOICE_" + stableCode(choice), choice,
                            benefit.getBenefitId(), keys, offerStatus(offer, policy, now));
                } else {
                    if (isGradeOnlyTitle(title)) {
                        addProgram(programsByCarrier, carrier, "KT_BASIC", "기본 혜택",
                                benefit.getBenefitId(), keys, offerStatus(offer, policy, now));
                    } else if (normalized.contains("월간")) {
                        String label = title.trim();
                        addProgram(programsByCarrier, carrier, "KT_MONTHLY_" + stableCode(label), label,
                                benefit.getBenefitId(), keys, offerStatus(offer, policy, now));
                    } else if (isGenericChannelOrGradeTitle(title)) {
                        addProgram(programsByCarrier, carrier, hasRegularSection ? "KT_REGULAR" : "KT_BASIC",
                                hasRegularSection ? "상시 혜택" : "기본 혜택", benefit.getBenefitId(), keys,
                                offerStatus(offer, policy, now));
                    } else {
                        String label = title == null ? null : title.trim();
                        if (label != null && !label.isBlank()) addProgram(programsByCarrier, carrier,
                                "KT_PARTNER_" + stableCode(label), label, benefit.getBenefitId(), keys,
                                offerStatus(offer, policy, now));
                    }
                }
            }
            return;
        }

        if (carrier == Carrier.LGU) {
            String category = normalizeProgramText(policy.getSourceCategory());
            String sourceKey = normalizeProgramText(policy.getSourceKey());
            String title = normalizeProgramText(policy.getCarrierBenefitName());
            String name = normalizeProgramText(benefit.getBenefitName());
            String candidate = category + " " + sourceKey + " " + title + " " + name + " " + offers.stream()
                    .map(BenefitOffer::title).filter(java.util.Objects::nonNull).collect(Collectors.joining(" "));
            if (candidate.contains("lg트윈스")) addWholeProgram(programsByCarrier, carrier, "LGU_LG_TWINS", "LG트윈스", benefit, offers);
            else if (candidate.contains("우리동네멤버십")) addWholeProgram(programsByCarrier, carrier, "LGU_LOCAL", "우리동네멤버십", benefit, offers);
            else if (candidate.contains("vip콕") || sourceKey.contains("vipcock")) addWholeProgram(programsByCarrier, carrier, "LGU_VIP_KKOK", "VIP콕", benefit, offers);
            else addWholeProgram(programsByCarrier, carrier, "LGU_BASIC", "기본 혜택", benefit, offers);
        }
    }

    private void addWholeProgram(Map<Carrier, Map<String, ProgramAccumulator>> programs, Carrier carrier,
                                 String code, String label, Benefit benefit, List<BenefitOffer> offers) {
        for (BenefitOffer offer : offers) {
            addProgram(programs, carrier, code, label, benefit.getBenefitId(), keysFor(offer), ProgramStatus.ACTIVE);
        }
        if (offers.isEmpty()) addProgram(programs, carrier, code, label, benefit.getBenefitId(), List.of(), ProgramStatus.ACTIVE);
    }

    private void addProgram(Map<Carrier, Map<String, ProgramAccumulator>> programs, Carrier carrier,
                            String code, String label, Long benefitId, List<String> offerKeys, ProgramStatus status) {
        ProgramAccumulator program = programs.computeIfAbsent(carrier, ignored -> new LinkedHashMap<>())
                .computeIfAbsent(code, ignored -> new ProgramAccumulator(code, label));
        program.add(benefitId, offerKeys, status);
    }

    private List<CarrierProgram> toPrograms(Map<String, ProgramAccumulator> programs) {
        return programs.values().stream()
                .sorted(Comparator.<ProgramAccumulator>comparingInt(program -> programOrder(program.code))
                        .thenComparing(program -> program.label))
                .map(program -> CarrierProgram.builder()
                .code(program.code).label(program.label).status(program.items.values().stream()
                        .allMatch(item -> item.status == ProgramStatus.UPCOMING) ? ProgramStatus.UPCOMING : ProgramStatus.ACTIVE)
                .items(program.items.entrySet().stream().map(entry -> CarrierProgramItem.builder()
                        .benefitId(entry.getKey()).offerKeys(entry.getValue().wholeRecord ? List.of()
                                : List.copyOf(entry.getValue().keys)).build()).toList())
                .build()).toList();
    }

    public boolean isCampaignCategory(BenefitCarrierPolicy policy) {
        return policy.getCarrier() == Carrier.SKT && policy.getSourceCategory() != null
                && (policy.getSourceCategory().equalsIgnoreCase("SKT_VIP_PICK")
                || policy.getSourceCategory().equalsIgnoreCase("SKT_T_DAY"));
    }

    public Optional<ProgramWindow> campaignWindow(BenefitCarrierPolicy policy, Instant now) {
        ProgramWindow window = policy.getConditions() == null ? null : policy.getConditions().programWindow();
        if (window == null || window.endsAt() == null || window.startsAt() != null && !window.startsAt().isBefore(window.endsAt())
                || !now.isBefore(window.endsAt())) return Optional.empty();
        return Optional.of(window);
    }

    public DatedOfferScope filterExpiredOffers(BenefitCarrierPolicy policy,
                                                BenefitConditions conditions,
                                                Instant now) {
        ProgramWindow window = policy.getConditions() == null ? null : policy.getConditions().programWindow();
        if (window != null && (window.endsAt() == null
                || window.startsAt() != null && !window.startsAt().isBefore(window.endsAt())
                || !now.isBefore(window.endsAt()))) {
            return new DatedOfferScope(null, true, true);
        }
        if (conditions == null || conditions.offers().isEmpty()) return new DatedOfferScope(conditions, false, false);
        List<BenefitOffer> retained = conditions.offers().stream()
                .filter(offer -> offerStatus(offer, policy, now) != null)
                .toList();
        boolean removed = retained.size() != conditions.offers().size();
        if (removed && retained.isEmpty()) return new DatedOfferScope(null, true, false);
        return new DatedOfferScope(removed ? conditions.withOffers(retained) : conditions, removed, false);
    }

    /** Null means the offer has an explicit end date in the past; ambiguous dates are left unclassified. */
    private ProgramStatus offerStatus(BenefitOffer offer, BenefitCarrierPolicy policy, Instant now) {
        ProgramWindow window = policy.getConditions() == null ? null : policy.getConditions().programWindow();
        if (window != null) {
            if (window.endsAt() == null || window.startsAt() != null && !window.startsAt().isBefore(window.endsAt())
                    || !now.isBefore(window.endsAt())) return null;
            return status(window, now);
        }
        OfferDateRange range = offerDateRange(offer);
        if (range == null) return ProgramStatus.ACTIVE;
        Instant start = range.start().atStartOfDay(SEOUL).toInstant();
        Instant end = range.end().plusDays(1).atStartOfDay(SEOUL).toInstant();
        if (!now.isBefore(end)) return null;
        return now.isBefore(start) ? ProgramStatus.UPCOMING : ProgramStatus.ACTIVE;
    }

    private OfferDateRange offerDateRange(BenefitOffer offer) {
        if (offer.availability().isEmpty()) return null;
        Matcher matcher = EXPLICIT_OFFER_PERIOD.matcher(String.join("\n", offer.availability()));
        Set<OfferDateRange> periods = new LinkedHashSet<>();
        while (matcher.find()) {
            try {
                LocalDate start = LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                        Integer.parseInt(matcher.group(3)));
                LocalDate end = LocalDate.of(Integer.parseInt(matcher.group(4)), Integer.parseInt(matcher.group(5)),
                        Integer.parseInt(matcher.group(6)));
                if (end.isBefore(start)) return null;
                periods.add(new OfferDateRange(start, end));
            } catch (java.time.DateTimeException | NumberFormatException invalidDate) {
                return null;
            }
        }
        return periods.size() == 1 ? periods.iterator().next() : null;
    }

    private ProgramStatus status(ProgramWindow window, Instant now) {
        return window.startsAt() != null && now.isBefore(window.startsAt()) ? ProgramStatus.UPCOMING : ProgramStatus.ACTIVE;
    }

    private boolean isVipPick(String title) {
        return title != null && title.toLowerCase(Locale.ROOT).contains("vip pick");
    }

    private boolean isTDay(String title) {
        return title != null && title.toLowerCase(Locale.ROOT).matches(".*\\bt\\s*day\\b.*");
    }

    private String normalizeProgramText(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replace("▶", "")
                .replaceAll("[\\s\\p{Punct}·]", "");
    }

    private List<String> keysFor(BenefitOffer offer) {
        return offer.key() == null || offer.key().isBlank() ? List.of() : List.of(offer.key());
    }

    private String choiceLabel(String title) {
        String clean = title == null ? "초이스" : title.replaceAll("[\\[\\]]", "").trim();
        String[] parts = clean.split("\\s*[—–-]\\s*", 2);
        if (parts.length == 2 && isGradeOnlyTitle(parts[1])) clean = parts[0].trim();
        return clean.toLowerCase(Locale.ROOT).contains("초이스") ? clean : "초이스";
    }

    private boolean isGradeOnlyTitle(String title) {
        String normalized = normalizeProgramText(title);
        if (!normalized.matches(".*(vip|vvip|gold|silver|white|일반|골드|실버|화이트|전등급).*")) return false;
        String grades = normalized.replace("kt멤버십", "").replace("대상", "").replace("전등급", "");
        return grades.isEmpty() && normalized.contains("전등급")
                || grades.matches("(vvip|vip|gold|silver|white|일반|골드|실버|화이트)+");
    }

    private boolean isGenericChannelOrGradeTitle(String title) {
        String normalized = normalizeProgramText(title);
        return normalized.isBlank() || normalized.matches("(vip|vvip|vvipvip|일반|골드|실버|white|silver|gold|basic)+")
                || normalized.contains("온라인") || normalized.contains("오프라인")
                || normalized.contains("현장") || normalized.contains("예매") || normalized.contains("매점");
    }

    private String stableCode(String value) {
        return Integer.toUnsignedString(value.toLowerCase(Locale.ROOT).hashCode(), 16).toUpperCase(Locale.ROOT);
    }

    private int programOrder(String code) {
        if (code.equals("SKT_BASIC") || code.equals("LGU_BASIC") || code.equals("KT_BASIC") || code.equals("KT_REGULAR")) return 0;
        if (code.equals("SKT_VIP_PICK") || code.equals("LGU_VIP_KKOK")) return 1;
        if (code.equals("KT_DALDAL")) return 1;
        if (code.equals("SKT_T_DAY") || code.equals("LGU_LOCAL")) return 2;
        if (code.equals("LGU_LG_TWINS")) return 3;
        if (code.endsWith("_DALDAL")) return 1;
        if (code.contains("CHOICE")) return 2;
        if (code.endsWith("_BIRTHDAY")) return 3;
        if (code.startsWith("KT_MONTHLY_")) return 4;
        if (code.endsWith("_OTHER")) return 4;
        return 5;
    }

    private static final class ProgramAccumulator {
        private final String code;
        private final String label;
        private final Map<Long, ProgramItemAccumulator> items = new LinkedHashMap<>();

        private ProgramAccumulator(String code, String label) {
            this.code = code;
            this.label = label;
        }

        private void add(Long benefitId, List<String> offerKeys, ProgramStatus status) {
            ProgramItemAccumulator item = items.computeIfAbsent(benefitId, ignored -> new ProgramItemAccumulator());
            if (status == ProgramStatus.ACTIVE) item.status = ProgramStatus.ACTIVE;
            if (offerKeys == null || offerKeys.isEmpty()) item.wholeRecord = true;
            else if (!item.wholeRecord) item.keys.addAll(offerKeys);
        }
    }

    private static final class ProgramItemAccumulator {
        private boolean wholeRecord;
        private ProgramStatus status = ProgramStatus.UPCOMING;
        private final Set<String> keys = new LinkedHashSet<>();
    }

    public record DatedOfferScope(BenefitConditions conditions,
                                  boolean removedExpired, boolean onlyExpired) {}

    private record OfferDateRange(LocalDate start, LocalDate end) {}

    public List<CarrierProgram> toPrograms(Carrier carrier) {
        return toPrograms(programsByCarrier.getOrDefault(carrier, Map.of()));
    }

    private String firstNonBlank(String first, String fallback) {
        return first != null && !first.isBlank() ? first : fallback;
    }

}
