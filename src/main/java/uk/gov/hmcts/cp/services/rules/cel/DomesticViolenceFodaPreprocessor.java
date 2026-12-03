package uk.gov.hmcts.cp.services.rules.cel;

import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.anyShortCodeIn;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.buildDefendantNames;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.groupResultsByOffence;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.upperOrNull;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.upperSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import uk.gov.hmcts.cp.openapi.model.DraftValidationRequest;
import uk.gov.hmcts.cp.openapi.model.OffenceDto;
import uk.gov.hmcts.cp.openapi.model.ResultLineDto;

/**
 * Produces one {@link DomesticViolenceFodaContext} per defendant per case for DR-DV-018 (CRA-383).
 *
 * <p>Offences are grouped by {@code (OffenceDto.defendantId, OffenceDto.caseUrn)}. The
 * {@code masterDefendantId} dedupe used by other preprocessors is deliberately NOT applied: one
 * person on two cases has a separate per-case defendant id, and AC7 requires each case to be
 * evaluated (and warned about) separately.
 *
 * <p>Per group the context counts:
 * <ul>
 *   <li>{@code dvMarkerCount} — 1 when any offence on the case (any defendant) lists a configured
 *       {@code caseMarkerCodes} entry in {@code OffenceDto.caseMarkers}, matched trimmed and
 *       case-insensitively.</li>
 *   <li>{@code finalOffenceCount} — offences with at least one category F result line.</li>
 *   <li>{@code substantiveFinalOffenceCount} — offences with at least one category F line whose short
 *       code is present and not in {@code excludedFinalShortCodes}.</li>
 *   <li>{@code fodaCount} — offences with any line (any category) in {@code suppressingShortCodes}.</li>
 * </ul>
 * Result lines are attributed by {@code offenceId} only; lines for offences absent from
 * {@code offences[]} are ignored. Result-line short codes are compared trimmed and case-insensitively,
 * like the configured codes. Case URNs are compared trimmed and upper-cased, so one case is
 * recognised however the caller formats its URN; the context carries that normalised URN. Offences
 * without a {@code caseUrn} or {@code defendantId} cannot be attributed to a defendant–case group and
 * are skipped. The full warning condition lives in YAML.
 */
@Component
public class DomesticViolenceFodaPreprocessor implements ValidationPreprocessor {

    public static final String QUALIFIER = "dv-marker-foda-missing";

    private static final String UNKNOWN_DEFENDANT = "Unknown";
    private static final String KEY_SEPARATOR = "|";

    private static final Comparator<OffenceDto> DISPLAY_ORDER = Comparator.comparing(
            OffenceDto::getOrderIndex, Comparator.nullsLast(Comparator.naturalOrder()));

    @Override
    public String type() {
        return QUALIFIER;
    }

    @Override
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops") // one context record per group
    public Map<String, DomesticViolenceFodaContext> preprocess(final DraftValidationRequest request,
                                                                final PreprocessingDefinition config) {
        final Map<String, List<OffenceDto>> groups = groupByDefendantAndCase(request.getOffences());
        final Map<String, DomesticViolenceFodaContext> result = new LinkedHashMap<>();
        if (!groups.isEmpty()) {
            final Set<String> dvCases = findMarkedCases(request.getOffences(),
                    upperSet(config.caseMarkerCodes()));
            final Set<String> excluded = upperSet(config.excludedFinalShortCodes());
            final Set<String> suppressing = upperSet(config.suppressingShortCodes());
            final Map<String, List<ResultLineDto>> linesByOffence = groupResultsByOffence(request);
            final Map<String, String> names = buildDefendantNames(request);

            for (final Map.Entry<String, List<OffenceDto>> group : groups.entrySet()) {
                final List<OffenceDto> offences = new ArrayList<>(group.getValue());
                offences.sort(DISPLAY_ORDER);
                final OffenceDto first = offences.getFirst();
                final String caseUrn = normaliseCaseUrn(first.getCaseUrn());

                long finalCount = 0;
                long substantiveCount = 0;
                long fodaCount = 0;
                for (final OffenceDto offence : offences) {
                    final List<ResultLineDto> lines =
                            linesByOffence.getOrDefault(offence.getOffenceId(), List.of());
                    if (lines.stream().anyMatch(DomesticViolenceFodaPreprocessor::isFinal)) {
                        finalCount++;
                    }
                    if (lines.stream().anyMatch(rl -> isFinal(rl) && isSubstantive(rl, excluded))) {
                        substantiveCount++;
                    }
                    if (anyShortCodeIn(lines, suppressing)) {
                        fodaCount++;
                    }
                }

                result.put(group.getKey(), new DomesticViolenceFodaContext(
                        first.getDefendantId(),
                        names.getOrDefault(first.getDefendantId(), UNKNOWN_DEFENDANT),
                        caseUrn,
                        dvCases.contains(caseUrn) ? 1L : 0L,
                        offences.size(),
                        finalCount,
                        substantiveCount,
                        fodaCount,
                        offences.stream().map(OffenceDto::getOffenceId).toList()));
            }
        }
        return result;
    }

    private static boolean isFinal(final ResultLineDto line) {
        return line.getCategory() == ResultLineDto.CategoryEnum.F;
    }

    /** A final line is a substantive outcome when it has a short code that is not excluded. */
    private static boolean isSubstantive(final ResultLineDto line, final Set<String> excluded) {
        final String code = upperOrNull(line.getShortCode());
        return code != null && !excluded.contains(code);
    }

    /** Canonical case key: trimmed and upper-cased; {@code null} stays {@code null}. */
    private static String normaliseCaseUrn(final String caseUrn) {
        return caseUrn == null ? null : caseUrn.trim().toUpperCase(Locale.ROOT);
    }

    /** Groups attributable offences by defendant id and case, preserving first-seen order. */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops") // one list per new group key
    private static Map<String, List<OffenceDto>> groupByDefendantAndCase(final List<OffenceDto> offences) {
        final Map<String, List<OffenceDto>> groups = new LinkedHashMap<>();
        for (final OffenceDto offence : offences) {
            if (StringUtils.hasText(offence.getCaseUrn()) && StringUtils.hasText(offence.getDefendantId())) {
                groups.computeIfAbsent(
                        offence.getDefendantId() + KEY_SEPARATOR + normaliseCaseUrn(offence.getCaseUrn()),
                        k -> new ArrayList<>()).add(offence);
            }
        }
        return groups;
    }

    /** Case URNs where any offence (any defendant) carries one of the configured marker codes. */
    private static Set<String> findMarkedCases(final List<OffenceDto> offences, final Set<String> markerCodes) {
        final Set<String> marked = new HashSet<>();
        for (final OffenceDto offence : offences) {
            if (offence.getCaseMarkers() != null && offence.getCaseMarkers().stream()
                    .anyMatch(m -> m != null && markerCodes.contains(m.trim().toUpperCase(Locale.ROOT)))) {
                marked.add(normaliseCaseUrn(offence.getCaseUrn()));
            }
        }
        return marked;
    }
}
