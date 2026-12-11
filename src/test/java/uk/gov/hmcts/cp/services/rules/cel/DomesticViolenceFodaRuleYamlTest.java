package uk.gov.hmcts.cp.services.rules.cel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Contract tests for {@code rules/DR-DV-018.yaml}: rule metadata, preprocessing configuration,
 * exact warning wording, and the CEL condition evaluated against every AC's count shape.
 */
class DomesticViolenceFodaRuleYamlTest {

    private static final String EXPECTED_MESSAGE =
            "This case has a Domestic Violence case marker. Before sharing, check whether "
                    + "'Finding of Domestic Abuse (FODA)' should be added to the results.";

    private static final RuleDefinition RULE = RuleDefinitionLoader.load("rules/DR-DV-018.yaml");

    private final CelExpressionEvaluator evaluator = new CelExpressionEvaluator();

    private static ConditionDefinition condition() {
        return RULE.conditions().getFirst();
    }

    @Nested
    @DisplayName("Rule metadata and preprocessing")
    class Metadata {

        @Test
        void load_ruleMetadata_should_match_ticket() {
            assertThat(RULE.id()).isEqualTo("DR-DV-018");
            assertThat(RULE.priority()).isEqualTo(19_000);
            assertThat(RULE.enabled()).isTrue();
            assertThat(RULE.conditions()).hasSize(1);
        }

        @Test
        void load_preprocessing_should_configure_marker_foda_and_excluded_codes() {
            final PreprocessingDefinition preprocessing = RULE.preprocessing();

            assertThat(preprocessing.type()).isEqualTo(DomesticViolenceFodaPreprocessor.QUALIFIER);
            assertThat(preprocessing.caseMarkerCodes()).containsExactly("DV");
            assertThat(preprocessing.suppressingShortCodes()).containsExactly("FODA");
            // Jira CRA-383 v2 "Excluded results" table (25 codes), in order, written literally.
            assertThat(preprocessing.excludedFinalShortCodes()).containsExactly(
                    "WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE", "ERR",
                    "ERRF", "DHD", "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH", "RESTRAO", "STAYP",
                    "RBBH", "SOCOR", "PDW", "RBBO", "DNULL");
        }

        @ParameterizedTest(name = "YAML excludes {0}")
        @ValueSource(strings = {
            "WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE", "ERR", "ERRF", "DHD",
            "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH", "RESTRAO", "STAYP", "RBBH", "SOCOR", "PDW", "RBBO", "DNULL"})
        void load_excludedFinalShortCodes_should_contain_each_jira_code(final String code) {
            assertThat(RULE.preprocessing().excludedFinalShortCodes()).contains(code);
        }
    }

    @Nested
    @DisplayName("AC8 – advisory DEFENDANT-level warning with exact wording")
    class Ac8Condition {

        @Test
        void load_condition_should_be_defendant_level_warning() {
            assertThat(condition().severity()).isEqualTo("WARNING");
            assertThat(condition().validationLevel()).isEqualTo(ValidationLevel.DEFENDANT);
            assertThat(condition().affectedDefendantSet()).isEqualTo("defendantId");
            assertThat(condition().errorMessageTemplate()).isNull();
        }

        /** FR-013 / Principle I: the YAML condition states all four Jira warning-condition clauses. */
        @Test
        void load_condition_should_state_all_four_jira_clauses() {
            assertThat(condition().expression().replaceAll("\\s+", " ").trim()).isEqualTo(
                    "dvMarkerCount > 0 && finalOffenceCount == offenceCount"
                            + " && substantiveFinalOffenceCount > 0 && fodaCount == 0");
        }

        @Test
        void load_messageTemplate_should_match_exact_wording() {
            assertThat(condition().messageTemplate().replaceAll("\\s+", " ").trim())
                    .isEqualTo(EXPECTED_MESSAGE);
        }
    }

    static Stream<Arguments> acCountShapes() {
        return Stream.of(
                Arguments.of("AC1 single substantive final", 1L, 1L, 1L, 1L, 0L, true),
                Arguments.of("AC2 mixed excluded and substantive", 1L, 2L, 2L, 1L, 0L, true),
                Arguments.of("AC3 one offence not final", 1L, 2L, 1L, 1L, 0L, false),
                Arguments.of("AC3 no offence final", 1L, 1L, 0L, 0L, 0L, false),
                Arguments.of("AC4 all excluded", 1L, 2L, 2L, 0L, 0L, false),
                Arguments.of("AC5 FODA present", 1L, 1L, 1L, 1L, 1L, false),
                Arguments.of("AC6 no DV marker", 0L, 1L, 1L, 1L, 0L, false),
                Arguments.of("empty group", 1L, 0L, 0L, 0L, 0L, false));
    }

    @ParameterizedTest(name = "{0} -> {6}")
    @MethodSource("acCountShapes")
    void evaluate_acCountShape_should_match_expected_outcome(final String scenario,
                                                            final long dvMarkerCount,
                                                            final long offenceCount,
                                                            final long finalOffenceCount,
                                                            final long substantiveFinalOffenceCount,
                                                            final long fodaCount,
                                                            final boolean expected) {
        final Map<String, Long> context = Map.of(
                "dvMarkerCount", dvMarkerCount,
                "offenceCount", offenceCount,
                "finalOffenceCount", finalOffenceCount,
                "substantiveFinalOffenceCount", substantiveFinalOffenceCount,
                "fodaCount", fodaCount);

        assertThat(evaluator.evaluate(condition().expression(), context))
                .as(scenario)
                .isEqualTo(expected);
    }
}
