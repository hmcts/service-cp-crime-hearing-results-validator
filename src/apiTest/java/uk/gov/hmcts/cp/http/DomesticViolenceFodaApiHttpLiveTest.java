package uk.gov.hmcts.cp.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

/**
 * Live HTTP coverage for DR-DV-018 (Domestic Violence case marker without FODA warning, CRA-383)
 * against a running service instance. Covers AC1–AC9; AC2/AC4 are parametrised over every Jira excluded code.
 *
 * <p>DR-DV-018 is enabled by its Flyway seed migration ({@code V1.020}) and this class never toggles
 * rule state — the PATCH round-trip lives only in {@link ValidationRulesApiHttpLiveTest}.
 *
 * <p>Fixtures use the substantive final result {@code FO} with {@code isConvicted: true} so no
 * other rule fires; AC9 sets {@code isConvicted: false} to co-trigger DR-CONV-006.
 */
class DomesticViolenceFodaApiHttpLiveTest {

    private static final String RULE_ID = "DR-DV-018";
    private static final String CONV_RULE_ID = "DR-CONV-006";
    private static final String URG_RULE_ID = "DR-URG-008";

    /** Jira excluded (non-substantive) category F short codes. */
    private static final String WITHDRAWN = "WDRN";
    private static final String DISMISSED = "DISM";
    private static final String OFF_PREFIX = "off-";
    private static final List<String> EXCLUDED_CODES = List.of(
            WITHDRAWN, "WDRNOFF", DISMISSED, "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE",
            "ERR", "ERRF", "DHD", "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH",
            "RESTRAO", "STAYP", "RBBH", "SOCOR", "PDW", "RBBO", "DNULL");
    private static final String WARNINGS = "warnings";
    private static final String ERRORS = "errors";
    private static final String VALIDATION_ISSUES = "validationIssues";
    private static final String AFFECTED_DEFENDANTS = "affectedDefendants";
    private static final String DEFENDANT_ID = "defendantId";
    private static final String VALIDATION_LEVEL = "validationLevel";
    private static final String IS_VALID = "isValid";
    private static final String DEFENDANT_LEVEL = "DEFENDANT";
    private static final String CASE_1 = "32DN1111111";
    private static final String CASE_2 = "32DN2222222";
    private static final String CASE_3 = "32DN3333333";
    private static final String DV = "[\"DV\"]";
    private static final String NO_MARKERS = "null";
    private static final String DEF_1 = "def-1";
    private static final String DEF_2 = "def-2";
    private static final String DEF_1A = "def-1a";
    private static final String DEF_1B = "def-1b";
    private static final String MASTER_1 = "master-1";
    private static final String OFF_1 = "off-1";
    private static final String OFF_2 = "off-2";
    private static final String DEF_1_JSON =
            "{\"defendantId\": \"def-1\", \"firstName\": \"Alex\", \"lastName\": \"Smith\"}";
    private static final String FINAL = "F";
    private static final String SUBSTANTIVE = "FO";
    private static final String INTERIM_CODE = "RI";
    private static final String INTERIM = "I";
    private static final String FODA = "FODA";
    private static final String ANCILLARY = "A";

    private static final String EXPECTED_MESSAGE =
            "This case has a Domestic Violence case marker. Before sharing, check whether "
                    + "'Finding of Domestic Abuse (FODA)' should be added to the results.";

    private final String baseUrl = System.getProperty("app.baseUrl", "http://localhost:8082");
    private final RestTemplate http = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    /** AC1: single substantive final result on a DV case without FODA → one DEFENDANT warning. */
    @Test
    void ac1_single_substantive_final_should_return_defendant_warning() throws Exception {
        final JsonNode json = postValidate(singleOffence("h-api-dv-ac1", line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        final List<JsonNode> warnings = issuesByRuleId(json, WARNINGS, RULE_ID);
        assertThat(warnings).hasSize(1);
        final JsonNode warning = warnings.getFirst();
        assertThat(warning.get("severity").asText()).isEqualTo("WARNING");
        assertThat(warning.get(VALIDATION_LEVEL).asText()).isEqualTo(DEFENDANT_LEVEL);
        assertThat(warning.get(AFFECTED_DEFENDANTS)).hasSize(1);
        assertThat(warning.get(AFFECTED_DEFENDANTS).get(0).get(DEFENDANT_ID).asText()).isEqualTo(DEF_1);
        assertThat(warning.get(AFFECTED_DEFENDANTS).get(0).get("message").asText()).isEqualTo(EXPECTED_MESSAGE);
        assertThat(json.get(WARNINGS)).hasSize(1);
    }

    /** AC2: excluded and substantive final results mixed → warning. */
    @Test
    void ac2_mixed_excluded_and_substantive_should_return_warning() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac2", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, WITHDRAWN, FINAL), line(OFF_2, DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    private static Stream<String> excludedCodes() {
        return EXCLUDED_CODES.stream();
    }

    /** AC2: each excluded code alongside a substantive final result → warning. */
    @ParameterizedTest(name = "AC2 excluded {0} + substantive FO")
    @MethodSource("excludedCodes")
    void ac2_each_excluded_code_with_substantive_should_return_warning(final String code) throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac2-" + code, List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, code, FINAL), line(OFF_2, DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
        assertThat(issuesByRuleId(json, ERRORS, RULE_ID)).isEmpty();
    }

    /** AC2: all 25 excluded codes (one per offence) plus one substantive offence → one warning. */
    @Test
    void ac2_all_excluded_codes_plus_one_substantive_should_return_warning() throws Exception {
        final List<String> offences = new ArrayList<>();
        final List<String> lines = new ArrayList<>();
        for (int i = 0; i < EXCLUDED_CODES.size(); i++) {
            offences.add(offence(OFF_PREFIX + i, DEF_1, CASE_1, i + 1, DV));
            lines.add(line(OFF_PREFIX + i, DEF_1, EXCLUDED_CODES.get(i), FINAL));
        }
        offences.add(offence("off-25", DEF_1, CASE_1, 26, DV));
        lines.add(line("off-25", DEF_1, SUBSTANTIVE, FINAL));

        final JsonNode json = postValidate(body("h-api-dv-ac2-all", List.of(DEF_1_JSON), offences, lines));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC3: "whatever results are on the other offences" — the offence without a final result alone decides. */
    @ParameterizedTest(name = "AC3 other offence {0} (F), second offence interim → no warning")
    @ValueSource(strings = {"FO", "IMP", "COEW", WITHDRAWN, DISMISSED})
    void ac3_interim_offence_whatever_other_final_result_should_not_return_warning(final String otherResult)
            throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac3e-" + otherResult, List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, otherResult, FINAL), line(OFF_2, DEF_1, INTERIM_CODE, INTERIM)))));
    }

    /** AC3: an offence with only an interim result → no warning. */
    @Test
    void ac3_interim_offence_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac3a", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1, INTERIM_CODE, INTERIM)))));
    }

    /** AC3: an offence with no result → no warning. */
    @Test
    void ac3_unresulted_offence_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac3b", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)))));
    }

    /** AC3: an offence whose only result line has no category is not finally resulted → no warning. */
    @Test
    void ac3_null_category_line_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(singleOffence("h-api-dv-ac3c", """
                {"resultLineId": "rl-off-1-FO", "shortCode": "FO", "category": null,
                 "label": "FO", "defendantId": "def-1", "offenceId": "off-1"}""")));
    }

    /** AC3/AC1: an interim line alongside a final line on the same offence still counts as final → warning. */
    @Test
    void ac3_interim_and_final_on_same_offence_should_return_warning() throws Exception {
        final JsonNode json = postValidate(singleOffence("h-api-dv-ac3d",
                line(OFF_1, DEF_1, INTERIM_CODE, INTERIM), line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC4: every final result is excluded → no warning. */
    @Test
    void ac4_all_excluded_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac4", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, WITHDRAWN, FINAL), line(OFF_2, DEF_1, DISMISSED, FINAL)))));
    }

    /** AC4: each excluded code as the only final result → no warning. */
    @ParameterizedTest(name = "AC4 excluded {0} only")
    @MethodSource("excludedCodes")
    void ac4_each_excluded_code_alone_should_not_return_warning(final String code) throws Exception {
        assertNoDvIssue(postValidate(singleOffence("h-api-dv-ac4-" + code, line(OFF_1, DEF_1, code, FINAL))));
    }

    /** AC4: all 25 excluded codes, one per offence → no warning. */
    @Test
    void ac4_every_excluded_code_on_its_own_offence_should_not_return_warning() throws Exception {
        final List<String> offences = new ArrayList<>();
        final List<String> lines = new ArrayList<>();
        for (int i = 0; i < EXCLUDED_CODES.size(); i++) {
            offences.add(offence(OFF_PREFIX + i, DEF_1, CASE_1, i + 1, DV));
            lines.add(line(OFF_PREFIX + i, DEF_1, EXCLUDED_CODES.get(i), FINAL));
        }
        assertNoDvIssue(postValidate(body("h-api-dv-ac4-all", List.of(DEF_1_JSON), offences, lines)));
    }

    /** AC5: FODA entered on one offence → no warning. */
    @Test
    void ac5_foda_present_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac5", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1, SUBSTANTIVE, FINAL),
                        line(OFF_2, DEF_1, FODA, ANCILLARY)))));
    }

    /** AC5: FODA only on a co-defendant's offence on the same DV case → warning for the defendant without FODA. */
    @Test
    void ac5_foda_on_co_defendant_offence_should_warn_only_defendant_without_foda() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac5b",
                List.of(DEF_1_JSON, defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_2, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_2, SUBSTANTIVE, FINAL),
                        line(OFF_2, DEF_2, FODA, ANCILLARY))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC6: no case in the hearing has the DV marker — several defendants and cases, all final → no warning. */
    @Test
    void ac6_several_cases_none_dv_marked_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac6e",
                List.of(DEF_1_JSON, defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, NO_MARKERS), offence(OFF_2, DEF_2, CASE_2, 1, "[\"VW\"]")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_2, SUBSTANTIVE, FINAL)))));
    }

    /** AC6: DV marker code matched trimmed and case-insensitively → warning. */
    @Test
    void ac6_padded_lower_case_dv_marker_should_return_warning() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac6c", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, "[\" dv \"]")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC6: the check keys off the marker type code, never the display label → no warning. */
    @Test
    void ac6_dv_display_label_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac6d", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, "[\"Domestic Violence\"]")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)))));
    }

    /** AC6: no case markers → no warning. */
    @Test
    void ac6_no_marker_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac6a", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, NO_MARKERS)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)))));
    }

    /** AC6: another case marker does not trigger the warning. */
    @Test
    void ac6_other_marker_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac6b", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, "[\"VW\"]")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)))));
    }

    /** AC7: two defendants across two DV cases → warning only for the qualifying pair. */
    @Test
    void ac7_multi_defendant_multi_case_should_warn_only_qualifying_pairs() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7a",
                List.of(defendant(DEF_1A, MASTER_1), defendant(DEF_1B, MASTER_1),
                        defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1A, CASE_1, 1, DV), offence(OFF_2, DEF_1B, CASE_2, 1, DV),
                        offence("off-3", DEF_2, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1A, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1B, SUBSTANTIVE, FINAL),
                        line(OFF_2, DEF_1B, FODA, ANCILLARY), line("off-3", DEF_2, INTERIM_CODE, INTERIM))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1A);
    }

    /** AC7: same person on a DV case and an unmarked case → warning for the DV case only. */
    @Test
    void ac7_same_person_two_cases_should_warn_per_case() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7b",
                List.of(defendant(DEF_1A, MASTER_1), defendant("def-1c", MASTER_1)),
                List.of(offence(OFF_1, DEF_1A, CASE_1, 1, DV), offence(OFF_2, "def-1c", CASE_3, 1, NO_MARKERS)),
                List.of(line(OFF_1, DEF_1A, SUBSTANTIVE, FINAL), line(OFF_2, "def-1c", SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1A);
    }

    /** AC7: same person, two qualifying DV cases → one warning per case (per-case defendant ids). */
    @Test
    void ac7_same_person_two_qualifying_cases_should_warn_once_per_case() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7c",
                List.of(defendant(DEF_1A, MASTER_1), defendant(DEF_1B, MASTER_1)),
                List.of(offence(OFF_1, DEF_1A, CASE_1, 1, DV), offence(OFF_2, DEF_1B, CASE_2, 1, DV)),
                List.of(line(OFF_1, DEF_1A, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1B, SUBSTANTIVE, FINAL))));

        final List<JsonNode> warnings = issuesByRuleId(json, WARNINGS, RULE_ID);
        assertThat(warnings).hasSize(2);
        assertThat(defendantIds(warnings)).containsExactlyInAnyOrder(DEF_1A, DEF_1B);
    }

    /** AC7: same per-case defendant id on two DV cases, FODA on CASE_2 only → one warning (CASE_1). */
    @Test
    void ac7_same_defendant_id_two_dv_cases_foda_on_one_should_warn_once() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7e", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_2, 1, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1, SUBSTANTIVE, FINAL),
                        line(OFF_2, DEF_1, FODA, ANCILLARY))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC7: differently formatted URNs of one case merge (AC3 holds def-1 back); without normalisation def-1 warns. */
    @Test
    void ac7_differently_formatted_urns_of_one_case_should_merge_into_one_group() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7d",
                List.of(DEF_1_JSON, defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1, " 32dn1111111 ", 1, DV), offence("off-3", DEF_1, CASE_1, 2, DV),
                        offence(OFF_2, DEF_2, CASE_1, 3, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line("off-3", DEF_1, INTERIM_CODE, INTERIM),
                        line(OFF_2, DEF_2, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_2);
    }

    /** AC4 per defendant: def-1's only result is excluded (WDRN), so only def-2 on the same DV case warns. */
    @Test
    void ac7_co_defendant_with_only_excluded_result_should_warn_only_for_other_defendant() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7h",
                List.of(DEF_1_JSON, defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_2, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, WITHDRAWN, FINAL), line(OFF_2, DEF_2, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_2);
    }

    /** AC10: an adjourned linked application (no case markers on its offence) does not hold back the warning. */
    @Test
    void ac10_sentenced_dv_case_with_adjourned_application_should_warn() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac10a", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence("app-1", DEF_1, CASE_1, 2, "[]")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line("app-1", DEF_1, INTERIM_CODE, INTERIM))));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC10: two defendants on one DV case, each with a linked application; neither holds back or suppresses. */
    @Test
    void ac10_two_defendants_each_with_application_should_warn_for_both() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac10c",
                List.of(DEF_1_JSON, defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_2, CASE_1, 2, DV),
                        offence("app-1", DEF_1, CASE_1, 3, "[]"), offence("app-2", DEF_2, CASE_1, 4, NO_MARKERS)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line("app-1", DEF_1, INTERIM_CODE, INTERIM),
                        line(OFF_2, DEF_2, "IMP", FINAL), line("app-2", DEF_2, FODA, ANCILLARY))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactlyInAnyOrder(DEF_1, DEF_2);
    }

    /** AC10: a linked application heard on its own (case not in the hearing) never warns. */
    @Test
    void ac10_application_heard_on_its_own_should_not_warn() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac10b", List.of(DEF_1_JSON),
                List.of(offence("app-1", DEF_1, CASE_1, 1, NO_MARKERS)),
                List.of(line("app-1", DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(issuesByRuleId(json, WARNINGS, RULE_ID)).isEmpty();
    }

    /** AC8: the warning does not block sharing and is cleared once FODA is added. */
    @Test
    void ac8_warning_does_not_block_and_clears_when_foda_added() throws Exception {
        final JsonNode before = postValidate(singleOffence("h-api-dv-ac8",
                line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)));
        assertThat(before.get(IS_VALID).asBoolean()).isTrue();
        assertThat(issuesByRuleId(before, WARNINGS, RULE_ID)).hasSize(1);
        assertThat(before.get(ERRORS).get(VALIDATION_ISSUES)).isEmpty();

        final JsonNode after = postValidate(singleOffence("h-api-dv-ac8",
                line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_1, DEF_1, FODA, ANCILLARY)));
        assertNoDvIssue(after);
    }

    /** AC9: shown alongside an offence-level warning from another rule, neither suppressed. */
    @Test
    void ac9_should_return_alongside_no_conviction_warning() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac9", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV, false)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(json.get(WARNINGS)).hasSize(2);
        final List<JsonNode> dv = issuesByRuleId(json, WARNINGS, RULE_ID);
        final List<JsonNode> conv = issuesByRuleId(json, WARNINGS, CONV_RULE_ID);
        assertThat(dv).hasSize(1);
        assertThat(dv.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo(DEFENDANT_LEVEL);
        assertThat(defendantIds(dv)).containsExactly(DEF_1);
        assertThat(conv).hasSize(1);
        assertThat(conv.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo("OFFENCE");
        assertThat(conv.getFirst().get("affectedOffences").get(0).get("offenceId").asText()).isEqualTo(OFF_1);
    }

    /** AC9: shown alongside another DEFENDANT-level warning (DR-URG-008), neither suppressed. */
    @Test
    void ac9_should_return_alongside_urgent_defendant_warning() throws Exception {
        final String crownConditionalBail = body("h-api-dv-ac9-urg", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV)
                        .replace("\"isConvicted\"", "\"bailStatus\": \"B\", \"isConvicted\"")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)))
                .replace("\"MAGISTRATES\"", "\"CROWN\"");

        final JsonNode json = postValidate(crownConditionalBail);

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(json.get(WARNINGS)).hasSize(2);
        final List<JsonNode> dv = issuesByRuleId(json, WARNINGS, RULE_ID);
        final List<JsonNode> urg = issuesByRuleId(json, WARNINGS, URG_RULE_ID);
        assertThat(dv).hasSize(1);
        assertThat(dv.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo(DEFENDANT_LEVEL);
        assertThat(defendantIds(dv)).containsExactly(DEF_1);
        assertThat(urg).hasSize(1);
        assertThat(urg.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo(DEFENDANT_LEVEL);
        assertThat(defendantIds(urg)).containsExactly(DEF_1);
    }

    /** AC3: an offence whose only line is a non-FODA ancillary (category A) result is not finally resulted. */
    @Test
    void ac3_ancillary_only_offence_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac3-anc", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1, "COSTS", ANCILLARY)))));
    }

    /** AC6: "whatever results have been entered" on a case without the DV marker → no warning. */
    @ParameterizedTest(name = "unmarked case resulted {0} → no DR-DV-018")
    @ValueSource(strings = {SUBSTANTIVE, "IMP", "COEW", WITHDRAWN, DISMISSED, INTERIM_CODE})
    void ac6_unmarked_case_whatever_result_should_not_return_warning(final String result) throws Exception {
        assertNoDvIssue(postValidate(body("h-api-dv-ac6-any-" + result, List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, "[\"VW\"]")),
                List.of(line(OFF_1, DEF_1, result, INTERIM_CODE.equals(result) ? INTERIM : FINAL)))));
    }

    /** AC6: another marker alongside DV does not prevent the match. */
    @Test
    void ac6_dv_alongside_other_marker_should_return_warning() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac6-multi", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, "[\"VW\", \"DV\"]")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1);
    }

    /** AC7: same per-case defendant id on two qualifying DV cases → one warning per case (not de-duplicated). */
    @Test
    void ac7_same_defendant_id_two_qualifying_dv_cases_should_warn_once_per_case() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7f", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_1, CASE_2, 1, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_1, SUBSTANTIVE, FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactly(DEF_1, DEF_1);
    }

    /** AC7: two defendants on the same DV case, both qualifying → one warning each. */
    @Test
    void ac7_two_defendants_same_dv_case_should_warn_for_each() throws Exception {
        final JsonNode json = postValidate(body("h-api-dv-ac7g",
                List.of(DEF_1_JSON, defendant(DEF_2, null)),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV), offence(OFF_2, DEF_2, CASE_1, 2, DV)),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_2, DEF_2, "IMP", FINAL))));

        assertThat(defendantIds(issuesByRuleId(json, WARNINGS, RULE_ID))).containsExactlyInAnyOrder(DEF_1, DEF_2);
    }

    /** AC8: the rule is served as an enabled WARNING rule at priority 19000 (read-only; never toggled here). */
    @Test
    void ac8_rule_detail_should_be_enabled_warning() throws Exception {
        final HttpHeaders headers = new HttpHeaders();
        headers.set("CJSCPPUID", "test-user");
        final ResponseEntity<String> response = http.exchange(
                baseUrl + "/api/validation/rules/" + RULE_ID, HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        final JsonNode json = mapper.readTree(response.getBody());
        assertThat(json.get("ruleId").asText()).isEqualTo(RULE_ID);
        assertThat(json.get("severity").asText()).isEqualTo("WARNING");
        assertThat(json.get("priority").asInt()).isEqualTo(19_000);
        assertThat(json.get("enabled").asBoolean()).isTrue();
    }

    /** AC9: DV + defendant-level DR-URG-008 + offence-level DR-CONV-006 in one response, each separate. */
    @Test
    void ac9_should_return_alongside_defendant_and_offence_level_warnings_together() throws Exception {
        final String combined = body("h-api-dv-ac9-all", List.of(DEF_1_JSON),
                List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV, false)
                        .replace("\"isConvicted\"", "\"bailStatus\": \"B\", \"isConvicted\"")),
                List.of(line(OFF_1, DEF_1, SUBSTANTIVE, FINAL)))
                .replace("\"MAGISTRATES\"", "\"CROWN\"");

        final JsonNode json = postValidate(combined);

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(json.get(WARNINGS)).hasSize(3);
        final List<JsonNode> dv = issuesByRuleId(json, WARNINGS, RULE_ID);
        assertThat(dv).hasSize(1);
        assertThat(dv.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo(DEFENDANT_LEVEL);
        assertThat(dv.getFirst().get(AFFECTED_DEFENDANTS).get(0).get("message").asText()).isEqualTo(EXPECTED_MESSAGE);
        final List<JsonNode> urg = issuesByRuleId(json, WARNINGS, URG_RULE_ID);
        assertThat(urg).hasSize(1);
        assertThat(urg.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo(DEFENDANT_LEVEL);
        final List<JsonNode> conv = issuesByRuleId(json, WARNINGS, CONV_RULE_ID);
        assertThat(conv).hasSize(1);
        assertThat(conv.getFirst().get(VALIDATION_LEVEL).asText()).isEqualTo("OFFENCE");
    }

    /** AC4: a final line with a blank short code is not substantive; padded excluded codes still match. */
    @ParameterizedTest(name = "excluded WDRN + final line with code {0} → no DR-DV-018")
    @ValueSource(strings = {"", " ", " DNULL "})
    void ac4_excluded_plus_blank_or_padded_code_should_not_return_warning(final String code) throws Exception {
        assertNoDvIssue(postValidate(singleOffence("h-api-dv-ac4-blank-" + code.trim(),
                line(OFF_1, DEF_1, WITHDRAWN, FINAL),
                line(OFF_1, DEF_1, code, FINAL).replace("rl-off-1-" + code, "rl-off-1-x" + code.trim()))));
    }

    /** AC5: a padded FODA code still suppresses. */
    @Test
    void ac5_padded_foda_should_not_return_warning() throws Exception {
        assertNoDvIssue(postValidate(singleOffence("h-api-dv-ac5-padded",
                line(OFF_1, DEF_1, SUBSTANTIVE, FINAL), line(OFF_1, DEF_1, " foda ", ANCILLARY))));
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static String offence(final String offenceId, final String defendantId, final String caseUrn,
                                  final int orderIndex, final String caseMarkersJson, final boolean convicted) {
        return """
                {"offenceId": "%s", "defendantId": "%s", "offenceCode": "TH68001",
                 "offenceTitle": "Theft from the person", "orderIndex": %d, "caseUrn": "%s",
                 "isConvicted": %b, "caseMarkers": %s}"""
                .formatted(offenceId, defendantId, orderIndex, caseUrn, convicted, caseMarkersJson);
    }

    private static String offence(final String offenceId, final String defendantId, final String caseUrn,
                                  final int orderIndex, final String caseMarkersJson) {
        return offence(offenceId, defendantId, caseUrn, orderIndex, caseMarkersJson, true);
    }

    private static String line(final String offenceId, final String defendantId, final String shortCode,
                               final String category) {
        return """
                {"resultLineId": "rl-%s-%s", "shortCode": "%s", "category": "%s",
                 "label": "%s", "defendantId": "%s", "offenceId": "%s"}"""
                .formatted(offenceId, shortCode, shortCode, category, shortCode, defendantId, offenceId);
    }

    private static String defendant(final String defendantId, final String masterDefendantId) {
        final String master = masterDefendantId == null ? "null" : "\"" + masterDefendantId + "\"";
        return """
                {"defendantId": "%s", "firstName": "Alex", "lastName": "Smith", "masterDefendantId": %s}"""
                .formatted(defendantId, master);
    }

    private static String body(final String hearingId, final List<String> defendants,
                               final List<String> offences, final List<String> lines) {
        return """
                {"hearingId": "%s", "hearingDay": "2026-11-24", "courtType": "MAGISTRATES",
                 "defendants": [%s], "offences": [%s], "resultLines": [%s]}"""
                .formatted(hearingId, String.join(",", defendants), String.join(",", offences),
                        String.join(",", lines));
    }

    private static String singleOffence(final String hearingId, final String... lines) {
        return body(hearingId, List.of(DEF_1_JSON), List.of(offence(OFF_1, DEF_1, CASE_1, 1, DV)), List.of(lines));
    }

    private static List<JsonNode> issuesByRuleId(final JsonNode json, final String section, final String ruleId) {
        final JsonNode node = ERRORS.equals(section) ? json.get(ERRORS).get(VALIDATION_ISSUES) : json.get(section);
        final List<JsonNode> issues = new ArrayList<>();
        node.forEach(n -> {
            if (ruleId.equals(n.get("ruleId").asText())) {
                issues.add(n);
            }
        });
        return issues;
    }

    private static List<String> defendantIds(final List<JsonNode> issues) {
        final List<String> ids = new ArrayList<>();
        issues.forEach(i -> i.get(AFFECTED_DEFENDANTS).forEach(d -> ids.add(d.get(DEFENDANT_ID).asText())));
        return ids;
    }

    private static void assertNoDvIssue(final JsonNode json) {
        assertThat(issuesByRuleId(json, WARNINGS, RULE_ID)).isEmpty();
        assertThat(issuesByRuleId(json, ERRORS, RULE_ID)).isEmpty();
    }

    private JsonNode postValidate(final String body) throws Exception {
        final HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("CJSCPPUID", "test-user");

        final ResponseEntity<String> response = http.exchange(
                baseUrl + "/api/validation/validate",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(response.getBody());
    }
}
