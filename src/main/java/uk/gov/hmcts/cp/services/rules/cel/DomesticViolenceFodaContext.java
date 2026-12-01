package uk.gov.hmcts.cp.services.rules.cel;

import java.util.List;
import java.util.Map;

/**
 * Per defendant-per-case summary produced by {@link DomesticViolenceFodaPreprocessor} and consumed
 * by the DR-DV-018 CEL condition.
 *
 * @param defendantId per-case defendant id ({@code OffenceDto.defendantId}) the context is anchored to
 * @param defendantName defendant display name
 * @param caseUrn case the defendant's offences belong to
 * @param dvMarkerCount 1 when the case carries a configured Domestic Violence marker code, else 0
 * @param offenceCount offences for the defendant on the case
 * @param finalOffenceCount of those, offences with at least one category F result
 * @param substantiveFinalOffenceCount of those, offences with at least one category F result that is
 *                                     not an excluded (non-substantive) result
 * @param fodaCount of those, offences with a suppressing (FODA) result
 * @param allOffenceIds offence ids in display order
 */
public record DomesticViolenceFodaContext(
        String defendantId,
        String defendantName,
        String caseUrn,
        long dvMarkerCount,
        long offenceCount,
        long finalOffenceCount,
        long substantiveFinalOffenceCount,
        long fodaCount,
        List<String> allOffenceIds
) implements RuleEvaluationContext {

    private static final String DEFENDANT_ID_SET = "defendantId";
    private static final String ALL_OFFENCE_IDS_SET = "allOffenceIds";

    @Override
    public Map<String, Long> toCelContext() {
        return Map.of(
                "dvMarkerCount", dvMarkerCount,
                "offenceCount", offenceCount,
                "finalOffenceCount", finalOffenceCount,
                "substantiveFinalOffenceCount", substantiveFinalOffenceCount,
                "fodaCount", fodaCount
        );
    }

    @Override
    public List<String> getDefendantIdSet(final String setName) {
        if (DEFENDANT_ID_SET.equals(setName)) {
            return List.of(defendantId);
        }
        throw new IllegalArgumentException("Unknown defendant set: " + setName);
    }

    @Override
    public List<String> getOffenceIdSet(final String setName) {
        if (ALL_OFFENCE_IDS_SET.equals(setName)) {
            return allOffenceIds;
        }
        throw new IllegalArgumentException("Unknown offence set: " + setName);
    }
}
