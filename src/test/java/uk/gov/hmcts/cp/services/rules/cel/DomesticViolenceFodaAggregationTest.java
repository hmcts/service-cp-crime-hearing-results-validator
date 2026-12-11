package uk.gov.hmcts.cp.services.rules.cel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.finalLine;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.line;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.singleDefendant;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.cp.openapi.model.AffectedDefendant;
import uk.gov.hmcts.cp.openapi.model.AffectedOffence;
import uk.gov.hmcts.cp.openapi.model.DraftValidationRequest;
import uk.gov.hmcts.cp.openapi.model.DraftValidationResponse;
import uk.gov.hmcts.cp.openapi.model.OffenceDto;
import uk.gov.hmcts.cp.openapi.model.ResultLineDto;
import uk.gov.hmcts.cp.openapi.model.ValidationIssue;
import uk.gov.hmcts.cp.services.feature.FeatureToggleService;
import uk.gov.hmcts.cp.services.impl.DefaultValidationService;
import uk.gov.hmcts.cp.services.rules.OffenceDisplayHelper;
import uk.gov.hmcts.cp.services.rules.RuleOverrideService;
import uk.gov.hmcts.cp.services.rules.ValidationIssueRecorder;
import uk.gov.hmcts.cp.services.rules.ValidationRule;

/**
 * DR-DV-018 (CRA-383) AC8/AC9 through the real aggregator: {@link DefaultValidationService} over the real
 * DR-DV-018, DR-URG-008 (defendant level) and DR-CONV-006 (offence level) YAML rules on one request.
 */
@DisplayName("DR-DV-018 – aggregated with other rules (AC8, AC9)")
class DomesticViolenceFodaAggregationTest {

    private static final String DV_RULE = "DR-DV-018";
    private static final String URG_RULE = "DR-URG-008";
    private static final String CONV_RULE = "DR-CONV-006";
    private static final String DEF_1 = "def-1";
    private static final String OFF_1 = "off-1";
    private static final String MESSAGE = "This case has a Domestic Violence case marker. Before sharing, check "
            + "whether 'Finding of Domestic Abuse (FODA)' should be added to the results.";

    private final OffenceDisplayHelper helper = new OffenceDisplayHelper();
    private DefaultValidationService service;

    @BeforeEach
    void setUp() {
        final FeatureToggleService toggle = mock(FeatureToggleService.class);
        when(toggle.isFeatureEnabled(anyString(), anyBoolean())).thenReturn(true);
        final List<ValidationRule> rules = List.of(
                rule("rules/DR-CONV-006.yaml", new NoConvictionPreprocessor()),
                rule("rules/DR-URG-008.yaml", new ConditionalBailPreprocessor()),
                rule("rules/DR-DV-018.yaml", new DomesticViolenceFodaPreprocessor()));
        service = new DefaultValidationService(rules, toggle, new MessageTemplateResolver(helper));
    }

    private CelValidationRule rule(final String path, final ValidationPreprocessor preprocessor) {
        return new CelValidationRule(path,
                new PreprocessorRegistry(List.of(preprocessor)),
                new CelExpressionEvaluator(),
                new MessageTemplateResolver(helper),
                helper,
                mock(RuleOverrideService.class),
                new ValidationIssueRecorder(new SimpleMeterRegistry()));
    }

    /** Crown court, conditional bail, unconvicted, DV case, substantive final result: all three rules qualify. */
    private static DraftValidationRequest combinedRequest(final ResultLineDto... extraLines) {
        final OffenceDto offence = OffenceDto.builder()
                .offenceId(OFF_1).defendantId(DEF_1).offenceCode("TH68001")
                .offenceTitle("Theft from the person").orderIndex(1).caseUrn("32DN1111111")
                .isConvicted(false).bailStatus(OffenceDto.BailStatusEnum.B).caseMarkers(List.of("DV"))
                .build();
        final ResultLineDto[] lines = new ResultLineDto[extraLines.length + 1];
        lines[0] = finalLine(OFF_1, "FO");
        System.arraycopy(extraLines, 0, lines, 1, extraLines.length);
        final DraftValidationRequest request = singleDefendant(List.of(offence), lines);
        request.setCourtType(DraftValidationRequest.CourtTypeEnum.CROWN);
        return request;
    }

    private static List<ValidationIssue> warningsFor(final DraftValidationResponse response, final String ruleId) {
        return response.getWarnings().stream().filter(w -> ruleId.equals(w.getRuleId())).toList();
    }

    @Test
    void validate_dvWithDefendantAndOffenceLevelWarnings_should_return_each_as_separate_warning() {
        final DraftValidationResponse response = service.validate(combinedRequest());

        assertThat(response.getIsValid()).isTrue();
        assertThat(response.getErrors().getValidationIssues()).isEmpty();
        assertThat(response.getRulesEvaluated()).containsExactly(CONV_RULE, URG_RULE, DV_RULE);
        assertThat(response.getWarnings()).hasSize(3)
                .extracting(ValidationIssue::getRuleId)
                .containsExactlyInAnyOrder(DV_RULE, URG_RULE, CONV_RULE);

        assertThat(warningsFor(response, DV_RULE)).singleElement().satisfies(w -> {
            assertThat(w.getValidationLevel()).isEqualTo(ValidationIssue.ValidationLevelEnum.DEFENDANT);
            assertThat(w.getAffectedDefendants()).singleElement().satisfies(d -> {
                assertThat(d.getDefendantId()).isEqualTo(DEF_1);
                assertThat(d.getMessage()).isEqualTo(MESSAGE);
            });
        });
        assertThat(warningsFor(response, URG_RULE)).singleElement().satisfies(w -> {
            assertThat(w.getValidationLevel()).isEqualTo(ValidationIssue.ValidationLevelEnum.DEFENDANT);
            assertThat(w.getAffectedDefendants()).extracting(AffectedDefendant::getDefendantId)
                    .containsExactly(DEF_1);
        });
        assertThat(warningsFor(response, CONV_RULE)).singleElement().satisfies(w -> {
            assertThat(w.getValidationLevel()).isEqualTo(ValidationIssue.ValidationLevelEnum.OFFENCE);
            assertThat(w.getAffectedOffences()).extracting(AffectedOffence::getOffenceId).containsExactly(OFF_1);
        });
    }

    @Test
    void validate_amendedWithFoda_should_clear_only_dv_warning() {
        final DraftValidationResponse before = service.validate(combinedRequest());
        final DraftValidationResponse after = service.validate(
                combinedRequest(line(OFF_1, DEF_1, "FODA", ResultLineDto.CategoryEnum.A)));

        assertThat(warningsFor(before, DV_RULE)).hasSize(1);
        assertThat(warningsFor(after, DV_RULE)).isEmpty();
        assertThat(after.getIsValid()).isTrue();
        assertThat(after.getWarnings()).extracting(ValidationIssue::getRuleId)
                .containsExactlyInAnyOrder(URG_RULE, CONV_RULE);
    }
}
