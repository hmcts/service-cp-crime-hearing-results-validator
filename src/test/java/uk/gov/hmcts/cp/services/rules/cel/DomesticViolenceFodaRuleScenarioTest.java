package uk.gov.hmcts.cp.services.rules.cel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.defendant;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.finalLine;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.line;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.offence;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.request;
import static uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFodaPreprocessorTest.singleDefendant;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.cp.openapi.model.AffectedDefendant;
import uk.gov.hmcts.cp.openapi.model.AffectedOffence;
import uk.gov.hmcts.cp.openapi.model.DraftValidationRequest;
import uk.gov.hmcts.cp.openapi.model.OffenceDto;
import uk.gov.hmcts.cp.openapi.model.ResultLineDto;
import uk.gov.hmcts.cp.openapi.model.ValidationIssue;
import uk.gov.hmcts.cp.services.rules.OffenceDisplayHelper;
import uk.gov.hmcts.cp.services.rules.RuleOverrideService;
import uk.gov.hmcts.cp.services.rules.ValidationIssueRecorder;
import uk.gov.hmcts.cp.services.rules.ValidationIssueResult;

/**
 * Rule-level acceptance tests for DR-DV-018 (CRA-383): the real YAML, the real
 * {@link DomesticViolenceFodaPreprocessor} resolved through {@link PreprocessorRegistry}, CEL evaluation and
 * message resolution, asserted on the produced {@link ValidationIssue}s — one {@code @Nested} class per AC.
 */
class DomesticViolenceFodaRuleScenarioTest {

    private static final String RULE_ID = "DR-DV-018";
    private static final String MESSAGE = "This case has a Domestic Violence case marker. Before sharing, check "
            + "whether 'Finding of Domestic Abuse (FODA)' should be added to the results.";
    private static final String DEF_1 = "def-1";
    private static final String CASE_1 = "32DN1111111";
    private static final String CASE_2 = "32DN2222222";
    private static final String CASE_3 = "32DN3333333";
    private static final List<String> DV = List.of("DV");

    private final OffenceDisplayHelper helper = new OffenceDisplayHelper();

    private final CelValidationRule dvRule = rule("rules/DR-DV-018.yaml", new DomesticViolenceFodaPreprocessor());

    private CelValidationRule rule(final String path, final ValidationPreprocessor preprocessor) {
        return new CelValidationRule(path,
                new PreprocessorRegistry(List.of(preprocessor)),
                new CelExpressionEvaluator(),
                new MessageTemplateResolver(helper),
                helper,
                mock(RuleOverrideService.class),
                new ValidationIssueRecorder(new SimpleMeterRegistry()));
    }

    private static List<ValidationIssue> issues(final CelValidationRule rule, final DraftValidationRequest req) {
        return rule.evaluate(req).stream().map(ValidationIssueResult::issue).toList();
    }

    private static List<String> defendantIds(final List<ValidationIssue> issues) {
        return issues.stream()
                .flatMap(i -> i.getAffectedDefendants().stream())
                .map(AffectedDefendant::getDefendantId)
                .toList();
    }

    private static void assertSingleDvWarning(final List<ValidationIssue> issues, final String defendantId) {
        assertThat(issues).singleElement().satisfies(issue -> {
            assertThat(issue.getRuleId()).isEqualTo(RULE_ID);
            assertThat(issue.getSeverity()).isEqualTo(ValidationIssue.SeverityEnum.WARNING);
            assertThat(issue.getValidationLevel()).isEqualTo(ValidationIssue.ValidationLevelEnum.DEFENDANT);
            assertThat(issue.getAffectedDefendants()).singleElement().satisfies(d -> {
                assertThat(d.getDefendantId()).isEqualTo(defendantId);
                assertThat(d.getMessage()).isEqualTo(MESSAGE);
            });
        });
    }

    /** AC1 fixture: DV case, one offence resulted FO (substantive final), no FODA. */
    private static DraftValidationRequest ac1Request() {
        return singleDefendant(List.of(offence("off-1", DEF_1, CASE_1, 1, DV)), finalLine("off-1", "FO"));
    }

    @Nested
    @DisplayName("AC1 – warning shown")
    class Ac1WarningShown {

        @Test
        void evaluate_singleSubstantiveFinalWithoutFoda_should_return_one_defendant_warning() {
            assertSingleDvWarning(issues(dvRule, ac1Request()), DEF_1);
        }

        @Test
        void evaluate_threeSubstantiveOffences_should_return_single_warning_for_defendant() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV),
                            offence("off-3", DEF_1, CASE_1, 3, DV)),
                    finalLine("off-1", "FO"), finalLine("off-2", "IMP"), finalLine("off-3", "COEW"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }
    }

    @Nested
    @DisplayName("AC2 – warning shown when excluded and non-excluded final results are mixed")
    class Ac2MixedResults {

        @Test
        void evaluate_excludedPlusSubstantive_should_return_one_warning() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "WDRN"), finalLine("off-2", "FO"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }

        @ParameterizedTest(name = "excluded {0} + substantive FO")
        @ValueSource(strings = {"WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE",
            "ERR", "ERRF", "DHD", "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH", "RESTRAO", "STAYP",
            "RBBH", "SOCOR", "PDW", "RBBO", "DNULL"})
        void evaluate_eachExcludedCodePlusSubstantive_should_return_one_warning(final String code) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", code), finalLine("off-2", "FO"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }
    }

    @Nested
    @DisplayName("AC3 – warning not shown when any offence does not have a final result")
    class Ac3NoFinalResult {

        @Test
        void evaluate_secondOffenceInterimOnly_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO"), line("off-2", DEF_1, "RI", ResultLineDto.CategoryEnum.I));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_secondOffenceUnresulted_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO"));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** "Whatever results are on the other offences": the offence without a final result alone decides. */
        @ParameterizedTest(name = "other offence resulted {0} (F), second offence interim → no issue")
        @ValueSource(strings = {"FO", "IMP", "COEW", "WDRN", "DISM"})
        void evaluate_interimOffenceWhateverOtherFinalResult_should_return_no_issue(final String otherResult) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", otherResult), line("off-2", DEF_1, "RI", ResultLineDto.CategoryEnum.I));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_nullCategoryLineOnly_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)), line("off-1", DEF_1, "FO", null));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** An offence whose only line is a non-FODA ancillary (category A) result is not finally resulted. */
        @Test
        void evaluate_secondOffenceAncillaryOnly_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO"), line("off-2", DEF_1, "COSTS", ResultLineDto.CategoryEnum.A));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** Interpretation lock-in: an interim line alongside a final line on the same offence still counts as final. */
        @Test
        void evaluate_interimAndFinalOnSameOffence_should_return_one_warning() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", DEF_1, "RI", ResultLineDto.CategoryEnum.I), finalLine("off-1", "FO"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }
    }

    @Nested
    @DisplayName("AC4 – warning not shown when every offence has an excluded result")
    class Ac4AllExcluded {

        /** A final line with no short code is not a substantive outcome. */
        @ParameterizedTest(name = "excluded WDRN + final line with code {0} → no issue")
        @ValueSource(strings = {"", " "})
        void evaluate_excludedPlusFinalLineWithoutShortCode_should_return_no_issue(final String code) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "WDRN"), finalLine("off-1", code));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @ParameterizedTest(name = "padded excluded code {0} → no issue")
        @ValueSource(strings = {" WDRN", "DNULL ", " dism "})
        void evaluate_paddedExcludedCode_should_return_no_issue(final String code) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)), finalLine("off-1", code));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_allExcludedFinals_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "WDRN"), finalLine("off-2", "DISM"));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @ParameterizedTest(name = "excluded {0} only")
        @ValueSource(strings = {"WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE",
            "ERR", "ERRF", "DHD", "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH", "RESTRAO", "STAYP",
            "RBBH", "SOCOR", "PDW", "RBBO", "DNULL"})
        void evaluate_eachExcludedCodeAlone_should_return_no_issue(final String code) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)), finalLine("off-1", code));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_everyExcludedCodeOnItsOwnOffence_should_return_no_issue() {
            final List<String> codes = DomesticViolenceFodaPreprocessorTest.EXCLUDED_CODES;
            final List<OffenceDto> offences = new ArrayList<>();
            final List<ResultLineDto> lines = new ArrayList<>();
            for (int i = 0; i < codes.size(); i++) {
                offences.add(offence("off-" + i, DEF_1, CASE_1, i + 1, DV));
                lines.add(finalLine("off-" + i, codes.get(i)));
            }

            assertThat(issues(dvRule, singleDefendant(offences, lines.toArray(ResultLineDto[]::new)))).isEmpty();
        }
    }

    @Nested
    @DisplayName("AC5 – warning not shown when FODA has been entered")
    class Ac5FodaEntered {

        @ParameterizedTest(name = "padded FODA {0} → no issue")
        @ValueSource(strings = {" FODA", "FODA ", " foda "})
        void evaluate_paddedFoda_should_return_no_issue(final String foda) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"), line("off-1", DEF_1, foda, ResultLineDto.CategoryEnum.A));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_fodaOnAnotherOffenceForDefendantOnCase_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO"), finalLine("off-2", "FO"),
                    line("off-2", DEF_1, "FODA", ResultLineDto.CategoryEnum.A));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @ParameterizedTest(name = "suppressing form \"{0}\" → no issue")
        @ValueSource(strings = {"FODA", "foda", "Foda"})
        void evaluate_eachFodaForm_should_return_no_issue(final String foda) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"), line("off-1", DEF_1, foda, ResultLineDto.CategoryEnum.A));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** FODA on a co-defendant's offence in the same DV case suppresses only the co-defendant. */
        @Test
        void evaluate_fodaOnCoDefendantOffenceInSameCase_should_warn_only_for_defendant_without_foda() {
            final DraftValidationRequest req = request(
                    List.of(defendant(DEF_1, "Alex", "Smith", null), defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(finalLine("off-1", "FO"),
                            line("off-2", "def-2", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-2", "def-2", "FODA", ResultLineDto.CategoryEnum.A)));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }
    }

    @Nested
    @DisplayName("AC6 – warning not shown when the case has no Domestic Violence marker")
    class Ac6NoDvMarker {

        @Test
        void evaluate_noCaseMarkers_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, null)), finalLine("off-1", "FO"));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_otherCaseMarkerOnly_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of("VW"))), finalLine("off-1", "FO"));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** "No case in the hearing has the DV marker": several defendants and cases, all finally resulted. */
        @Test
        void evaluate_severalCasesNoneDvMarked_should_return_no_issue() {
            final DraftValidationRequest req = request(
                    List.of(defendant(DEF_1, "Alex", "Smith", null), defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", DEF_1, CASE_1, 1, null),
                            offence("off-2", "def-2", CASE_2, 1, List.of("VW"))),
                    List.of(finalLine("off-1", "FO"), line("off-2", "def-2", "FO", ResultLineDto.CategoryEnum.F)));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        @Test
        void evaluate_paddedLowerCaseDvMarker_should_return_one_warning() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of(" dv "))), finalLine("off-1", "FO"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }

        /** The check keys off the marker type code, never the display label. */
        @Test
        void evaluate_dvDisplayLabelInsteadOfCode_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of("Domestic Violence"))),
                    finalLine("off-1", "FO"));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** "Whatever results have been entered": final, excluded and interim results on an unmarked case. */
        @ParameterizedTest(name = "unmarked case resulted {0} → no issue")
        @ValueSource(strings = {"FO", "IMP", "COEW", "WDRN", "DISM", "RI"})
        void evaluate_unmarkedCaseWhateverResult_should_return_no_issue(final String result) {
            final ResultLineDto.CategoryEnum category = "RI".equals(result)
                    ? ResultLineDto.CategoryEnum.I : ResultLineDto.CategoryEnum.F;
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of("VW"))),
                    line("off-1", DEF_1, result, category));

            assertThat(issues(dvRule, req)).isEmpty();
        }

        /** Another marker alongside DV does not prevent the match. */
        @ParameterizedTest(name = "markers {0} → warning")
        @ValueSource(strings = {"VW,DV", "DV,VW", "YC,VW,DV"})
        void evaluate_dvAlongsideOtherMarkers_should_return_one_warning(final String markers) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of(markers.split(",")))),
                    finalLine("off-1", "FO"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }

        @ParameterizedTest(name = "DV marker form \"{0}\" → warning")
        @ValueSource(strings = {"DV", "dv", "Dv", " DV", "DV ", " dv "})
        void evaluate_eachDvMarkerForm_should_return_one_warning(final String marker) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of(marker))), finalLine("off-1", "FO"));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }

        @ParameterizedTest(name = "non-DV marker \"{0}\" → no issue")
        @ValueSource(strings = {"VW", "YC", "DVX", "XDV", "D V", "", " ", "Domestic Violence"})
        void evaluate_eachNonDvMarker_should_return_no_issue(final String marker) {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of(marker))), finalLine("off-1", "FO"));

            assertThat(issues(dvRule, req)).isEmpty();
        }
    }

    @Nested
    @DisplayName("AC7 – evaluated per defendant and per case")
    class Ac7PerDefendantPerCase {

        @Test
        void evaluate_twoDefendantsTwoCases_should_warn_only_qualifying_pair() {
            final DraftValidationRequest req = request(
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1b", "Alex", "Smith", "master-1"),
                            defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1a", "def-1a", CASE_1, 1, DV),
                            offence("off-1b", "def-1b", CASE_2, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(line("off-1a", "def-1a", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-1b", "def-1b", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-1b", "def-1b", "FODA", ResultLineDto.CategoryEnum.A),
                            line("off-2", "def-2", "RI", ResultLineDto.CategoryEnum.I)));

            assertSingleDvWarning(issues(dvRule, req), "def-1a");
        }

        @Test
        void evaluate_samePersonDvCaseAndUnmarkedCase_should_warn_for_dv_case_only() {
            final DraftValidationRequest req = request(
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1c", "Alex", "Smith", "master-1")),
                    List.of(offence("off-1a", "def-1a", CASE_1, 1, DV),
                            offence("off-1c", "def-1c", CASE_3, 1, null)),
                    List.of(line("off-1a", "def-1a", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-1c", "def-1c", "FO", ResultLineDto.CategoryEnum.F)));

            assertSingleDvWarning(issues(dvRule, req), "def-1a");
        }

        @Test
        void evaluate_samePersonTwoQualifyingDvCases_should_warn_once_per_case() {
            final DraftValidationRequest req = request(
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1b", "Alex", "Smith", "master-1")),
                    List.of(offence("off-1a", "def-1a", CASE_1, 1, DV),
                            offence("off-1b", "def-1b", CASE_2, 1, DV)),
                    List.of(line("off-1a", "def-1a", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-1b", "def-1b", "FO", ResultLineDto.CategoryEnum.F)));

            final List<ValidationIssue> result = issues(dvRule, req);

            assertThat(result).hasSize(2).allSatisfy(i -> assertThat(i.getRuleId()).isEqualTo(RULE_ID));
            assertThat(defendantIds(result)).containsExactlyInAnyOrder("def-1a", "def-1b");
        }

        /**
         * Same per-case defendant id on two qualifying DV cases: one warning per case, both naming that id
         * (warnings are not de-duplicated by defendant).
         */
        @Test
        void evaluate_sameDefendantIdTwoQualifyingDvCases_should_warn_once_per_case() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_2, 1, DV)),
                    finalLine("off-1", "FO"), finalLine("off-2", "FO"));

            final List<ValidationIssue> result = issues(dvRule, req);

            assertThat(result).hasSize(2).allSatisfy(i -> assertThat(i.getRuleId()).isEqualTo(RULE_ID));
            assertThat(defendantIds(result)).containsExactly(DEF_1, DEF_1);
        }

        /** Same per-case defendant id on two DV cases, FODA on CASE_2 only: CASE_1 still warns. */
        @Test
        void evaluate_sameDefendantIdTwoDvCasesFodaOnOne_should_warn_for_case_without_foda_only() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_2, 1, DV)),
                    finalLine("off-1", "FO"), finalLine("off-2", "FO"),
                    line("off-2", DEF_1, "FODA", ResultLineDto.CategoryEnum.A));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }
    }

    @Nested
    @DisplayName("AC8 – warning does not block sharing and clears when amended")
    class Ac8NonBlocking {

        @Test
        void evaluate_qualifyingRequest_should_raise_warning_severity_only() {
            assertThat(issues(dvRule, ac1Request()))
                    .isNotEmpty()
                    .allSatisfy(i -> assertThat(i.getSeverity()).isEqualTo(ValidationIssue.SeverityEnum.WARNING));
        }

        @Test
        void evaluate_sameRequestAmendedWithFoda_should_clear_warning() {
            assertThat(issues(dvRule, ac1Request())).hasSize(1);

            final DraftValidationRequest amended = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"), line("off-1", DEF_1, "FODA", ResultLineDto.CategoryEnum.A));

            assertThat(issues(dvRule, amended)).isEmpty();
        }
    }

    @Nested
    @DisplayName("AC9 – shown alongside other warnings")
    class Ac9AlongsideOthers {

        @Test
        void evaluate_unconvictedSentencedOffence_should_return_dv_and_no_conviction_warnings_separately() {
            final OffenceDto unconvicted = OffenceDto.builder()
                    .offenceId("off-1").defendantId(DEF_1).offenceCode("TH68001")
                    .offenceTitle("Theft from the person").orderIndex(1).caseUrn(CASE_1)
                    .isConvicted(false).caseMarkers(DV)
                    .build();
            final DraftValidationRequest req = singleDefendant(List.of(unconvicted), finalLine("off-1", "FO"));
            final CelValidationRule convRule = rule("rules/DR-CONV-006.yaml", new NoConvictionPreprocessor());

            final List<ValidationIssue> dv = issues(dvRule, req);
            final List<ValidationIssue> conv = issues(convRule, req);

            assertSingleDvWarning(dv, DEF_1);
            assertThat(conv).singleElement().satisfies(issue -> {
                assertThat(issue.getRuleId()).isEqualTo("DR-CONV-006");
                assertThat(issue.getValidationLevel()).isEqualTo(ValidationIssue.ValidationLevelEnum.OFFENCE);
                assertThat(issue.getAffectedOffences())
                        .extracting(AffectedOffence::getOffenceId).containsExactly("off-1");
            });
            assertThat(dv.getFirst().getRuleId()).isNotEqualTo(conv.getFirst().getRuleId());
            assertThat(dv.getFirst().getValidationLevel()).isNotEqualTo(conv.getFirst().getValidationLevel());
        }

        @Test
        void evaluate_crownConditionalBailEnded_should_return_dv_and_urgent_defendant_warnings_separately() {
            final OffenceDto conditionalBail = OffenceDto.builder()
                    .offenceId("off-1").defendantId(DEF_1).offenceCode("TH68001")
                    .offenceTitle("Theft from the person").orderIndex(1).caseUrn(CASE_1)
                    .isConvicted(true).bailStatus(OffenceDto.BailStatusEnum.B).caseMarkers(DV)
                    .build();
            final DraftValidationRequest req = singleDefendant(List.of(conditionalBail), finalLine("off-1", "FO"));
            req.setCourtType(DraftValidationRequest.CourtTypeEnum.CROWN);
            final CelValidationRule urgRule = rule("rules/DR-URG-008.yaml", new ConditionalBailPreprocessor());

            final List<ValidationIssue> dv = issues(dvRule, req);
            final List<ValidationIssue> urg = issues(urgRule, req);

            assertSingleDvWarning(dv, DEF_1);
            assertThat(urg).singleElement().satisfies(issue -> {
                assertThat(issue.getRuleId()).isEqualTo("DR-URG-008");
                assertThat(issue.getValidationLevel()).isEqualTo(ValidationIssue.ValidationLevelEnum.DEFENDANT);
                assertThat(defendantIds(List.of(issue))).containsExactly(DEF_1);
            });
        }
    }

    @Nested
    @DisplayName("AC10 – linked application offences are ignored")
    class Ac10ApplicationOffences {

        /** Callers send application offences with the case's URN and defendant id but no case markers. */
        private static OffenceDto applicationOffence(final String offenceId) {
            return offence(offenceId, DEF_1, CASE_1, 9, null);
        }

        @Test
        void evaluate_sentencedDvCaseWithAdjournedApplication_should_return_one_warning() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), applicationOffence("app-1")),
                    finalLine("off-1", "IMP"),
                    line("app-1", DEF_1, "ADJ", ResultLineDto.CategoryEnum.I));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }

        @Test
        void evaluate_fodaOnlyOnApplicationOffence_should_still_return_warning() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), applicationOffence("app-1")),
                    finalLine("off-1", "IMP"),
                    line("app-1", DEF_1, "FODA", ResultLineDto.CategoryEnum.A));

            assertSingleDvWarning(issues(dvRule, req), DEF_1);
        }

        @Test
        void evaluate_applicationHeardOnItsOwn_should_return_no_issue() {
            final DraftValidationRequest req = singleDefendant(
                    List.of(applicationOffence("app-1")),
                    finalLine("app-1", "IMP"));

            assertThat(issues(dvRule, req)).isEmpty();
        }
    }
}
