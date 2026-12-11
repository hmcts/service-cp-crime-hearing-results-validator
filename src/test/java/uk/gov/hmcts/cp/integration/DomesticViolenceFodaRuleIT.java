package uk.gov.hmcts.cp.integration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * End-to-end tests for DR-DV-018 (Domestic Violence case marker without FODA warning, CRA-383)
 * over the public validate endpoint.
 *
 * <p>DR-DV-018 is enabled by its Flyway seed migration and nothing in the suite disables it. Per
 * the design rules, runtime override / severity-ceiling behaviour is not re-tested here.
 *
 * <p>Fixtures use the substantive final result {@code FO} on a non-motoring offence with
 * {@code isConvicted: true}, so no other rule fires; AC9 deliberately sets {@code isConvicted: false}
 * to co-trigger DR-CONV-006.
 */
class DomesticViolenceFodaRuleIT extends IntegrationTestBase {

    private static final String VALIDATE_URL = "/api/validation/validate";
    private static final String DV_WARNINGS = "$.warnings[?(@.ruleId=='DR-DV-018')]";
    private static final String DV_ERRORS = "$.errors.validationIssues[?(@.ruleId=='DR-DV-018')]";
    private static final String CONV_WARNINGS = "$.warnings[?(@.ruleId=='DR-CONV-006')]";
    private static final String URG_WARNINGS = "$.warnings[?(@.ruleId=='DR-URG-008')]";

    /** Jira excluded (non-substantive) category F short codes. */
    static final List<String> EXCLUDED_CODES = List.of(
            "WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE",
            "ERR", "ERRF", "DHD", "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH",
            "RESTRAO", "STAYP", "RBBH", "SOCOR", "PDW", "RBBO", "DNULL");

    static final String EXPECTED_MESSAGE =
            "This case has a Domestic Violence case marker. Before sharing, check whether "
                    + "'Finding of Domestic Abuse (FODA)' should be added to the results.";

    static final String CASE_1 = "32DN1111111";
    static final String CASE_2 = "32DN2222222";
    static final String CASE_3 = "32DN3333333";
    static final String DV = "[\"DV\"]";
    static final String NO_MARKERS = "null";
    static final String DEF_1_JSON =
            "{\"defendantId\": \"def-1\", \"firstName\": \"Alex\", \"lastName\": \"Smith\"}";

    static Stream<String> excludedCodes() {
        return EXCLUDED_CODES.stream();
    }

    // ── JSON fixture helpers ──────────────────────────────────────────────────

    static String offence(final String offenceId, final String defendantId, final String caseUrn,
                          final int orderIndex, final String caseMarkersJson, final boolean convicted) {
        return """
                {"offenceId": "%s", "defendantId": "%s", "offenceCode": "TH68001",
                 "offenceTitle": "Theft from the person", "orderIndex": %d, "caseUrn": "%s",
                 "isConvicted": %b, "caseMarkers": %s}"""
                .formatted(offenceId, defendantId, orderIndex, caseUrn, convicted, caseMarkersJson);
    }

    static String offence(final String offenceId, final String defendantId, final String caseUrn,
                          final int orderIndex, final String caseMarkersJson) {
        return offence(offenceId, defendantId, caseUrn, orderIndex, caseMarkersJson, true);
    }

    static String line(final String offenceId, final String defendantId, final String shortCode,
                       final String category) {
        return """
                {"resultLineId": "rl-%s-%s", "shortCode": "%s", "category": "%s",
                 "label": "%s", "defendantId": "%s", "offenceId": "%s"}"""
                .formatted(offenceId, shortCode, shortCode, category, shortCode, defendantId, offenceId);
    }

    static String defendant(final String defendantId, final String first, final String last,
                            final String masterDefendantId) {
        final String master = masterDefendantId == null ? "null" : "\"" + masterDefendantId + "\"";
        return """
                {"defendantId": "%s", "firstName": "%s", "lastName": "%s", "masterDefendantId": %s}"""
                .formatted(defendantId, first, last, master);
    }

    static String body(final String hearingId, final List<String> defendants,
                       final List<String> offences, final List<String> lines) {
        return """
                {
                  "hearingId": "%s",
                  "hearingDay": "2026-11-24",
                  "courtType": "MAGISTRATES",
                  "defendants": [%s],
                  "offences": [%s],
                  "resultLines": [%s]
                }"""
                .formatted(hearingId, String.join(",", defendants), String.join(",", offences),
                        String.join(",", lines));
    }

    /** Single DV-marked offence for def-1 with the given result lines. */
    static String singleOffence(final String hearingId, final String... lines) {
        return body(hearingId, List.of(DEF_1_JSON),
                List.of(offence("off-1", "def-1", CASE_1, 1, DV)), List.of(lines));
    }

    private ResultActions validate(final String body) throws Exception {
        return mockMvc.perform(post(VALIDATE_URL)
                        .header("CJSCPPUID", "test-user")
                        .header("CPP-ACTION", "validation-service.validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    private void expectNoDvIssue(final String body) throws Exception {
        validate(body)
                .andExpect(jsonPath(DV_WARNINGS, empty()))
                .andExpect(jsonPath(DV_ERRORS, empty()));
    }

    // ── US1 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC1 – warning shown for DV case finally resulted without FODA")
    class Ac1WarningShown {

        @Test
        void validate_singleSubstantiveFinal_should_return_defendant_level_warning() throws Exception {
            validate(singleOffence("h-ac1", line("off-1", "def-1", "FO", "F")))
                    .andExpect(jsonPath("$.isValid", is(true)))
                    .andExpect(jsonPath("$.warnings", hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".severity", contains("WARNING")))
                    .andExpect(jsonPath(DV_WARNINGS + ".validationLevel", contains("DEFENDANT")))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].message", contains(EXPECTED_MESSAGE)))
                    .andExpect(jsonPath(DV_ERRORS, empty()));
        }
    }

    @Nested
    @DisplayName("AC2 – warning shown when excluded and substantive final results are mixed")
    class Ac2MixedResults {

        @Test
        void validate_excludedPlusSubstantive_should_return_single_warning() throws Exception {
            validate(body("h-ac2", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "WDRN", "F"),
                            line("off-2", "def-1", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[0].defendantId", contains("def-1")));
        }

        @ParameterizedTest(name = "excluded {0} + substantive FO")
        @MethodSource("uk.gov.hmcts.cp.integration.DomesticViolenceFodaRuleIT#excludedCodes")
        void validate_eachExcludedCodePlusSubstantive_should_return_single_warning(final String code)
                throws Exception {
            validate(body("h-ac2-" + code, List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", code, "F"),
                            line("off-2", "def-1", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[0].defendantId", contains("def-1")))
                    .andExpect(jsonPath(DV_ERRORS, empty()));
        }

        @Test
        void validate_allExcludedCodesPlusOneSubstantive_should_return_single_warning() throws Exception {
            final List<String> offences = new ArrayList<>();
            final List<String> lines = new ArrayList<>();
            for (int i = 0; i < EXCLUDED_CODES.size(); i++) {
                offences.add(offence("off-" + i, "def-1", CASE_1, i + 1, DV));
                lines.add(line("off-" + i, "def-1", EXCLUDED_CODES.get(i), "F"));
            }
            offences.add(offence("off-25", "def-1", CASE_1, 26, DV));
            lines.add(line("off-25", "def-1", "FO", "F"));

            validate(body("h-ac2-all", List.of(DEF_1_JSON), offences, lines))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }
    }

    @Nested
    @DisplayName("AC8 – warning does not block sharing and clears when FODA is added")
    class Ac8NonBlockingAndCleared {

        @Test
        void validate_warningOnly_should_leave_results_valid() throws Exception {
            validate(singleOffence("h-ac8a", line("off-1", "def-1", "FO", "F")))
                    .andExpect(jsonPath("$.isValid", is(true)))
                    .andExpect(jsonPath("$.errors.validationIssues", empty()))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)));
        }

        @Test
        void validate_amendedWithFoda_should_clear_warning() throws Exception {
            validate(singleOffence("h-ac8b", line("off-1", "def-1", "FO", "F")))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)));

            expectNoDvIssue(singleOffence("h-ac8b",
                    line("off-1", "def-1", "FO", "F"),
                    line("off-1", "def-1", "FODA", "A")));
        }
    }

    // ── US2 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC3 – no warning when any offence lacks a final result")
    class Ac3NotAllFinal {

        /** An offence whose only line is a non-FODA ancillary (category A) result is not finally resulted. */
        @Test
        void validate_secondOffenceAncillaryOnly_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac3-anc", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV), offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"), line("off-2", "def-1", "COSTS", "A"))));
        }

        @Test
        void validate_secondOffenceInterim_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac3a", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-1", "RI", "I"))));
        }

        @Test
        void validate_secondOffenceUnresulted_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac3b", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"))));
        }

        /** "Whatever results are on the other offences": the offence without a final result alone decides. */
        @ParameterizedTest(name = "other offence {0} (F), second offence interim → no warning")
        @ValueSource(strings = {"FO", "IMP", "COEW", "WDRN", "DISM"})
        void validate_interimOffenceWhateverOtherFinalResult_should_not_warn(final String otherResult)
                throws Exception {
            expectNoDvIssue(body("h-ac3e-" + otherResult, List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", otherResult, "F"),
                            line("off-2", "def-1", "RI", "I"))));
        }

        @Test
        void validate_nullCategoryLineOnly_should_not_warn() throws Exception {
            expectNoDvIssue(singleOffence("h-ac3c", """
                    {"resultLineId": "rl-off-1-FO", "shortCode": "FO", "category": null,
                     "label": "FO", "defendantId": "def-1", "offenceId": "off-1"}"""));
        }

        /** Interpretation lock-in: an interim line alongside a final line on the same offence still warns. */
        @Test
        void validate_interimAndFinalOnSameOffence_should_warn() throws Exception {
            validate(singleOffence("h-ac3d",
                    line("off-1", "def-1", "RI", "I"),
                    line("off-1", "def-1", "FO", "F")))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }
    }

    @Nested
    @DisplayName("AC4 – no warning when every final result is excluded")
    class Ac4AllExcluded {

        /** A final line with a blank short code is not a substantive outcome; padded excluded codes still match. */
        @ParameterizedTest(name = "excluded WDRN + final line with code {0} → no DR-DV-018")
        @ValueSource(strings = {"", " ", " DNULL "})
        void validate_excludedPlusBlankOrPaddedCode_should_not_warn(final String code) throws Exception {
            expectNoDvIssue(singleOffence("h-ac4-blank-" + code.trim(),
                    line("off-1", "def-1", "WDRN", "F"),
                    line("off-1", "def-1", code, "F").replace("rl-off-1-" + code, "rl-off-1-x" + code.trim())));
        }

        @Test
        void validate_allExcluded_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac4", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "WDRN", "F"),
                            line("off-2", "def-1", "DISM", "F"))));
        }

        @ParameterizedTest(name = "excluded {0} only")
        @MethodSource("uk.gov.hmcts.cp.integration.DomesticViolenceFodaRuleIT#excludedCodes")
        void validate_eachExcludedCodeAlone_should_not_warn(final String code) throws Exception {
            expectNoDvIssue(singleOffence("h-ac4-" + code, line("off-1", "def-1", code, "F")));
        }

        @Test
        void validate_everyExcludedCodeOnItsOwnOffence_should_not_warn() throws Exception {
            final List<String> offences = new ArrayList<>();
            final List<String> lines = new ArrayList<>();
            for (int i = 0; i < EXCLUDED_CODES.size(); i++) {
                offences.add(offence("off-" + i, "def-1", CASE_1, i + 1, DV));
                lines.add(line("off-" + i, "def-1", EXCLUDED_CODES.get(i), "F"));
            }
            expectNoDvIssue(body("h-ac4-all", List.of(DEF_1_JSON), offences, lines));
        }
    }

    @Nested
    @DisplayName("AC5 – no warning when FODA has been entered")
    class Ac5FodaPresent {

        @Test
        void validate_paddedFoda_should_not_warn() throws Exception {
            expectNoDvIssue(singleOffence("h-ac5-padded",
                    line("off-1", "def-1", "FO", "F"), line("off-1", "def-1", " foda ", "A")));
        }

        @Test
        void validate_fodaOnSecondOffence_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac5", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-1", "FO", "F"),
                            line("off-2", "def-1", "FODA", "A"))));
        }

        /** FODA on a co-defendant's offence in the same DV case suppresses only the co-defendant. */
        @Test
        void validate_fodaOnCoDefendantOffenceInSameCase_should_warn_only_for_defendant_without_foda()
                throws Exception {
            validate(body("h-ac5b",
                    List.of(DEF_1_JSON, defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-2", "FO", "F"),
                            line("off-2", "def-2", "FODA", "A"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }
    }

    @Nested
    @DisplayName("AC6 – no warning without the Domestic Violence marker")
    class Ac6NoDvMarker {

        /** "Whatever results have been entered" on a case without the DV marker. */
        @ParameterizedTest(name = "unmarked case resulted {0} → no DR-DV-018")
        @ValueSource(strings = {"FO", "IMP", "COEW", "WDRN", "DISM", "RI"})
        void validate_unmarkedCaseWhateverResult_should_not_warn(final String result) throws Exception {
            expectNoDvIssue(body("h-ac6-any-" + result, List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, "[\"VW\"]")),
                    List.of(line("off-1", "def-1", result, "RI".equals(result) ? "I" : "F"))));
        }

        /** Another marker alongside DV does not prevent the match. */
        @Test
        void validate_dvAlongsideOtherMarker_should_warn() throws Exception {
            validate(body("h-ac6-multi", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, "[\"VW\", \"DV\"]")),
                    List.of(line("off-1", "def-1", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }

        @Test
        void validate_noMarkers_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac6a", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, NO_MARKERS)),
                    List.of(line("off-1", "def-1", "FO", "F"))));
        }

        @Test
        void validate_otherMarkerOnly_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac6b", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, "[\"VW\"]")),
                    List.of(line("off-1", "def-1", "FO", "F"))));
        }

        /** "No case in the hearing has the DV marker": several defendants and cases, all finally resulted. */
        @Test
        void validate_severalCasesNoneDvMarked_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac6e",
                    List.of(DEF_1_JSON, defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1", CASE_1, 1, NO_MARKERS),
                            offence("off-2", "def-2", CASE_2, 1, "[\"VW\"]")),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-2", "FO", "F"))));
        }

        @Test
        void validate_paddedLowerCaseDvMarker_should_warn() throws Exception {
            validate(body("h-ac6c", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, "[\" dv \"]")),
                    List.of(line("off-1", "def-1", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }

        /** The check keys off the marker type code, never the display label. */
        @Test
        void validate_dvDisplayLabelInsteadOfCode_should_not_warn() throws Exception {
            expectNoDvIssue(body("h-ac6d", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, "[\"Domestic Violence\"]")),
                    List.of(line("off-1", "def-1", "FO", "F"))));
        }
    }

    // ── US3 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC7 – evaluated per defendant and per case")
    class Ac7PerDefendantPerCase {

        /** Same per-case defendant id on two qualifying DV cases: one warning per case (not de-duplicated). */
        @Test
        void validate_sameDefendantIdTwoQualifyingDvCases_should_warn_once_per_case() throws Exception {
            validate(body("h-ac7f", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_2, 1, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-1", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(2)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId",
                            contains("def-1", "def-1")));
        }

        @Test
        void validate_twoDefendantsSameDvCase_should_warn_for_each() throws Exception {
            validate(body("h-ac7g",
                    List.of(DEF_1_JSON, defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-2", "IMP", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(2)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId",
                            containsInAnyOrder("def-1", "def-2")));
        }

        @Test
        void validate_twoDefendantsTwoCases_should_warn_only_qualifying_pair() throws Exception {
            validate(body("h-ac7a",
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1b", "Alex", "Smith", "master-1"),
                            defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1a", CASE_1, 1, DV),
                            offence("off-2", "def-1b", CASE_2, 1, DV),
                            offence("off-3", "def-2", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1a", "FO", "F"),
                            line("off-2", "def-1b", "FO", "F"),
                            line("off-2", "def-1b", "FODA", "A"),
                            line("off-3", "def-2", "RI", "I"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1a")));
        }

        @Test
        void validate_samePersonDvCaseAndUnmarkedCase_should_warn_for_dv_case_only() throws Exception {
            validate(body("h-ac7b",
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1c", "Alex", "Smith", "master-1")),
                    List.of(offence("off-1", "def-1a", CASE_1, 1, DV),
                            offence("off-2", "def-1c", CASE_3, 1, NO_MARKERS)),
                    List.of(line("off-1", "def-1a", "FO", "F"),
                            line("off-2", "def-1c", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1a")));
        }

        @Test
        void validate_samePersonTwoQualifyingCases_should_warn_once_per_case() throws Exception {
            validate(body("h-ac7c",
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1b", "Alex", "Smith", "master-1")),
                    List.of(offence("off-1", "def-1a", CASE_1, 1, DV),
                            offence("off-2", "def-1b", CASE_2, 1, DV)),
                    List.of(line("off-1", "def-1a", "FO", "F"),
                            line("off-2", "def-1b", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(2)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId",
                            containsInAnyOrder("def-1a", "def-1b")));
        }

        /** Same per-case defendant id on two DV cases, FODA on CASE_2 only: CASE_1 still warns. */
        @Test
        void validate_sameDefendantIdTwoDvCasesFodaOnOne_should_warn_once() throws Exception {
            validate(body("h-ac7e", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-1", CASE_2, 1, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-2", "def-1", "FO", "F"),
                            line("off-2", "def-1", "FODA", "A"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }

        /** AC4 applies per defendant: def-1's only result is excluded, so only def-2 warns. */
        @Test
        void validate_coDefendantWithOnlyExcludedResult_should_warn_only_for_other_defendant() throws Exception {
            validate(body("h-ac7h",
                    List.of(DEF_1_JSON, defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1", "WDRN", "F"),
                            line("off-2", "def-2", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-2")));
        }

        /**
         * def-1's padded-URN offence (FO) and canonical-URN offence (RI) are one case only if URNs are
         * normalised; then AC3 holds def-1 back. Without normalisation def-1 would also warn.
         */
        @Test
        void validate_differentlyFormattedUrnsOfOneCase_should_merge_into_one_group() throws Exception {
            validate(body("h-ac7d",
                    List.of(DEF_1_JSON, defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1", " 32dn1111111 ", 1, DV),
                            offence("off-3", "def-1", CASE_1, 2, DV),
                            offence("off-2", "def-2", CASE_1, 3, DV)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("off-3", "def-1", "RI", "I"),
                            line("off-2", "def-2", "FO", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-2")));
        }
    }

    // ── US4 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC9 – shown alongside other warnings")
    class Ac9AlongsideOtherWarnings {

        /** DV + defendant-level DR-URG-008 + offence-level DR-CONV-006 in one response, each separate. */
        @Test
        void validate_dvWithDefendantAndOffenceLevelWarnings_should_return_all_three() throws Exception {
            final String combined = body("h-ac9-all", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV, false)
                            .replace("\"isConvicted\"", "\"bailStatus\": \"B\", \"isConvicted\"")),
                    List.of(line("off-1", "def-1", "FO", "F")))
                    .replace("\"MAGISTRATES\"", "\"CROWN\"");

            validate(combined)
                    .andExpect(jsonPath("$.isValid", is(true)))
                    .andExpect(jsonPath("$.warnings", hasSize(3)))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".validationLevel", contains("DEFENDANT")))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].message", contains(EXPECTED_MESSAGE)))
                    .andExpect(jsonPath(URG_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(URG_WARNINGS + ".validationLevel", contains("DEFENDANT")))
                    .andExpect(jsonPath(CONV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(CONV_WARNINGS + ".validationLevel", contains("OFFENCE")))
                    .andExpect(jsonPath(CONV_WARNINGS + ".affectedOffences[*].offenceId", contains("off-1")));
        }

        @Test
        void validate_unconvictedSentencedOffence_should_return_dv_and_conv_warnings() throws Exception {
            validate(body("h-ac9", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV, false)),
                    List.of(line("off-1", "def-1", "FO", "F"))))
                    .andExpect(jsonPath("$.isValid", is(true)))
                    .andExpect(jsonPath("$.warnings", hasSize(2)))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".validationLevel", contains("DEFENDANT")))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")))
                    .andExpect(jsonPath(CONV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(CONV_WARNINGS + ".validationLevel", contains("OFFENCE")))
                    .andExpect(jsonPath(CONV_WARNINGS + ".affectedOffences[*].offenceId", contains("off-1")));
        }

        @Test
        void validate_crownConditionalBailEnded_should_return_dv_and_urgent_defendant_warnings() throws Exception {
            final String crownConditionalBail = body("h-ac9-urg", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV)
                            .replace("\"isConvicted\"", "\"bailStatus\": \"B\", \"isConvicted\"")),
                    List.of(line("off-1", "def-1", "FO", "F")))
                    .replace("\"MAGISTRATES\"", "\"CROWN\"");

            validate(crownConditionalBail)
                    .andExpect(jsonPath("$.isValid", is(true)))
                    .andExpect(jsonPath("$.warnings", hasSize(2)))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".validationLevel", contains("DEFENDANT")))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")))
                    .andExpect(jsonPath(URG_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(URG_WARNINGS + ".validationLevel", contains("DEFENDANT")))
                    .andExpect(jsonPath(URG_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }
    }

    // ── US5 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC10 – linked application offences are ignored")
    class Ac10ApplicationOffences {

        /** Callers send application offences with the case's URN and defendant id but no case markers. */
        @Test
        void validate_sentencedDvCaseWithAdjournedApplication_should_warn() throws Exception {
            validate(body("h-ac10a", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("app-1", "def-1", CASE_1, 2, "[]")),
                    List.of(line("off-1", "def-1", "IMP", "F"),
                            line("app-1", "def-1", "ADJ", "I"))))
                    .andExpect(jsonPath("$.isValid", is(true)))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId", contains("def-1")));
        }

        @Test
        void validate_fodaOnlyOnApplicationOffence_should_still_warn() throws Exception {
            validate(body("h-ac10-foda", List.of(DEF_1_JSON),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("app-1", "def-1", CASE_1, 2, NO_MARKERS)),
                    List.of(line("off-1", "def-1", "IMP", "F"),
                            line("app-1", "def-1", "FODA", "A"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(1)));
        }

        /** Two defendants, each with a linked application: neither application holds back or suppresses. */
        @Test
        void validate_twoDefendantsEachWithApplication_should_warn_for_both() throws Exception {
            validate(body("h-ac10c",
                    List.of(DEF_1_JSON, defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1", CASE_1, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV),
                            offence("app-1", "def-1", CASE_1, 3, "[]"),
                            offence("app-2", "def-2", CASE_1, 4, NO_MARKERS)),
                    List.of(line("off-1", "def-1", "FO", "F"),
                            line("app-1", "def-1", "RI", "I"),
                            line("off-2", "def-2", "IMP", "F"),
                            line("app-2", "def-2", "FODA", "A"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(2)))
                    .andExpect(jsonPath(DV_WARNINGS + ".affectedDefendants[*].defendantId",
                            containsInAnyOrder("def-1", "def-2")));
        }

        @Test
        void validate_applicationHeardOnItsOwn_should_not_warn() throws Exception {
            validate(body("h-ac10b", List.of(DEF_1_JSON),
                    List.of(offence("app-1", "def-1", CASE_1, 1, NO_MARKERS)),
                    List.of(line("app-1", "def-1", "IMP", "F"))))
                    .andExpect(jsonPath(DV_WARNINGS, hasSize(0)));
        }
    }
}
