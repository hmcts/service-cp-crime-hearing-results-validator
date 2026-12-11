package uk.gov.hmcts.cp.services.rules.cel;

import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.buildDefendantNames;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.groupResultsByOffence;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.hasUpperCode;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.upperOrNull;
import static uk.gov.hmcts.cp.services.rules.cel.PreprocessorHelper.upperSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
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
 * <p>Only offences whose <em>own</em> {@code OffenceDto.caseMarkers} list a configured
 * {@code caseMarkerCodes} entry (matched stripped and case-insensitively) are grouped and evaluated
 * (AC10). Callers put their case's markers on every case offence but none on linked court application
 * or court order offences, which they send with the case's URN and defendant id; so an unmarked
 * offence is an application offence (or the case is not DV-marked) and is ignored, and an application
 * heard without its case never warns. Groups without a DV-marked offence get no context at all, so
 * hearings without a DV case cost no counting work.
 *
 * <p>Per group the context counts (over its DV-marked offences):
 * <ul>
 *   <li>{@code dvMarkerCount} — always 1 here (only DV-marked offences form groups); kept so the YAML
 *       condition states Jira clause 1, "the case has the Domestic Violence case marker" (FR-013,
 *       Constitution Principle I).</li>
 *   <li>{@code offenceCount} — evaluated offences.</li>
 *   <li>{@code finalOffenceCount} — offences with at least one category F result line.</li>
 *   <li>{@code substantiveFinalOffenceCount} — offences with at least one category F line whose short
 *       code is present and not in {@code excludedFinalShortCodes}.</li>
 *   <li>{@code fodaCount} — offences with any line (any category) in {@code suppressingShortCodes}.</li>
 * </ul>
 * Result lines are attributed by {@code offenceId} only; lines for offences absent from
 * {@code offences[]} are ignored. Result-line short codes are compared stripped and case-insensitively,
 * like the configured codes. Case URNs are compared stripped and upper-cased, and defendant ids
 * stripped (case kept), so one defendant–case is recognised however the caller pads or formats them;
 * key parts are escaped so a separator inside an id cannot merge two pairs. The context carries the
 * normalised case URN but the defendant id exactly as the caller sent it, so the UI can match the
 * warning to its defendant. Offences
 * without a {@code caseUrn} or {@code defendantId} cannot be attributed to a defendant–case group and
 * are skipped; a null {@code offences} list is treated as empty. The full warning condition lives in
 * YAML.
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
        final Map<String, List<OffenceDto>> groups =
                groupMarkedByDefendantAndCase(request.getOffences(), upperSet(config.caseMarkerCodes()));
        final Map<String, DomesticViolenceFodaContext> result = new LinkedHashMap<>();
        if (!groups.isEmpty()) {
            final Set<String> excluded = upperSet(config.excludedFinalShortCodes());
            final Set<String> suppressing = upperSet(config.suppressingShortCodes());
            final Map<String, List<ResultLineDto>> linesByOffence = groupResultsByOffence(request);
            final Map<String, String> names = buildDefendantNames(request);

            for (final Map.Entry<String, List<OffenceDto>> group : groups.entrySet()) {
                final List<OffenceDto> offences = new ArrayList<>(group.getValue());
                offences.sort(DISPLAY_ORDER);
                final OffenceDto first = offences.getFirst();
                // The warning carries the id exactly as the caller sent it, so the UI can match it.
                final String defendantId = first.getDefendantId();
                final String caseUrn = normaliseCaseUrn(first.getCaseUrn());

                long finalCount = 0;
                long substantiveCount = 0;
                long fodaCount = 0;
                for (final OffenceDto offence : offences) {
                    boolean hasFinal = false;
                    boolean hasSubstantive = false;
                    boolean hasFoda = false;
                    for (final ResultLineDto line
                            : linesByOffence.getOrDefault(offence.getOffenceId(), List.of())) {
                        final boolean isFinal = line.getCategory() == ResultLineDto.CategoryEnum.F;
                        hasFinal |= isFinal;
                        hasSubstantive |= isFinal && isSubstantive(line, excluded);
                        hasFoda |= hasUpperCode(line, suppressing);
                    }
                    finalCount += hasFinal ? 1 : 0;
                    substantiveCount += hasSubstantive ? 1 : 0;
                    fodaCount += hasFoda ? 1 : 0;
                }

                result.put(group.getKey(), new DomesticViolenceFodaContext(
                        defendantId,
                        // raw id as sent first; stripped id for a caller padding it only in offences[]
                        names.getOrDefault(defendantId,
                                names.getOrDefault(defendantId.strip(), UNKNOWN_DEFENDANT)),
                        caseUrn,
                        1L,
                        offences.size(),
                        finalCount,
                        substantiveCount,
                        fodaCount,
                        offences.stream().map(OffenceDto::getOffenceId).toList()));
            }
        }
        return result;
    }

    /** A final line is a substantive outcome when it has a short code that is not excluded. */
    private static boolean isSubstantive(final ResultLineDto line, final Set<String> excluded) {
        final String code = upperOrNull(line.getShortCode());
        return code != null && !excluded.contains(code);
    }

    /** Escapes the key separator so distinct defendant–case pairs never share a key (e.g. "A|B"+"C" vs "A"+"B|C"). */
    private static String escapeKeyPart(final String part) {
        return part.replace("\\", "\\\\").replace(KEY_SEPARATOR, "\\" + KEY_SEPARATOR);
    }

    /** Canonical case key: stripped and upper-cased. Only called for offences with a non-blank URN. */
    private static String normaliseCaseUrn(final String caseUrn) {
        return caseUrn.strip().toUpperCase(Locale.ROOT);
    }

    /**
     * Groups attributable, DV-marked offences by defendant id and case, preserving first-seen order;
     * unmarked offences (application offences, or a case without the DV marker) are left out (AC10).
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops") // one list per new group key
    private static Map<String, List<OffenceDto>> groupMarkedByDefendantAndCase(final List<OffenceDto> offences,
                                                                               final Set<String> markerCodes) {
        final Map<String, List<OffenceDto>> groups = new LinkedHashMap<>();
        for (final OffenceDto offence : offences == null ? List.<OffenceDto>of() : offences) {
            if (StringUtils.hasText(offence.getCaseUrn()) && StringUtils.hasText(offence.getDefendantId())
                    && hasMarker(offence, markerCodes)) {
                groups.computeIfAbsent(
                        escapeKeyPart(offence.getDefendantId().strip()) + KEY_SEPARATOR
                                + escapeKeyPart(normaliseCaseUrn(offence.getCaseUrn())),
                        k -> new ArrayList<>()).add(offence);
            }
        }
        return groups;
    }

    /** True when the offence itself lists one of the configured marker codes (AC10: case offences only). */
    private static boolean hasMarker(final OffenceDto offence, final Set<String> markerCodes) {
        return offence.getCaseMarkers() != null && offence.getCaseMarkers().stream()
                .map(PreprocessorHelper::upperOrNull)
                .filter(Objects::nonNull)
                .anyMatch(markerCodes::contains);
    }
}
