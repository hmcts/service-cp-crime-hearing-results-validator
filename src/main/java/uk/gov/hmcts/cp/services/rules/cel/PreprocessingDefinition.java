package uk.gov.hmcts.cp.services.rules.cel;

import java.util.List;
import lombok.Builder;

/**
 * YAML-backed preprocessing configuration for a CEL validation rule.
 */
@Builder
public record PreprocessingDefinition(
        String type,
        List<String> filterShortCodes,
        String groupBy,
        int skipWhenGroupCount,
        List<String> relevantOffenceCodes,
        List<String> excludedFinalShortCodes,
        List<String> extendedTestShortCodes,
        List<String> remandShortCodes,
        List<String> ctlShortCodes,

        // YRO-specific short-code lists (used by YouthRehabilitationPreprocessor)
        List<String> yroOrderShortCodes,
        List<String> curfewShortCodes,
        List<String> curfewTagShortCodes,
        List<String> furtherCurfewShortCodes,

        // Community-order-specific short-code lists (used by CommunityOrderEndDatePreprocessor;
        // the curfew* lists above are shared with YRO)
        List<String> communityOrderShortCodes,
        List<String> alcoholAbstinenceShortCodes,

        // ConditionalBailPreprocessor: non-Category-F short codes that end conditional bail
        List<String> bailEndingShortCodes,

        // Endorsable-offence-specific short-code lists (used by EndorsableOffencePreprocessor)
        List<String> satisfyingShortCodes,

        // Sexual-offence-notification-specific fields (used by
        // SexualOffenceNotificationPreprocessor)
        String qualifyingMisCode,
        List<String> adultNotificationShortCodes,
        List<String> youthNotificationShortCodes,

        // Drug-driving-course-reduction-specific short codes (used by
        // DrugDrivingCourseReductionPreprocessor)
        List<String> courseReductionShortCodes,

        // Application-result-offence-specific field (used by
        // ApplicationResultOffencePreprocessor)
        List<String> applicationOnlyShortCodes,

        // Non-endorsable-offence-warning fields (used by NonEndorsableOffencePreprocessor)
        List<String> endorsementShortCodes,
        List<String> disqualificationTriggerShortCodes,

        // PreReleaseBailConditionPreprocessor: remand-type conditional bail parent short codes
        List<String> remandConditionalBailShortCodes,

        // PreReleaseBailConditionPreprocessor: CCIC parent short code(s)
        List<String> ccicShortCodes,

        // PreReleaseBailConditionPreprocessor: CCSC parent short code(s)
        List<String> ccscShortCodes,

        // PreReleaseBailConditionPreprocessor: pre-release bail condition child short codes
        List<String> preReleaseBailConditionShortCodes,

        // PreReleaseBailCustodyPreprocessor: remand bail change detection
        List<String> conditionalBailResultCodes,
        List<String> crownCourtBailCodes,
        List<String> triggerBailConditionCodes,

        // Domestic-violence-FODA-specific fields (used by DomesticViolenceFodaPreprocessor):
        // case marker type codes that make a case DV-marked, and result short codes (FODA)
        // whose presence suppresses the warning
        List<String> caseMarkerCodes,
        List<String> suppressingShortCodes) {
}
